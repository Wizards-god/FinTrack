// "Lock FinTrack": when it's on, the app asks for your fingerprint (or face, or the phone's PIN) when
// it opens, and again when you come back to it after a while away. It uses Android's own prompt
// (androidx.biometric), so it looks and works like every other app's lock on a Galaxy phone.
//
// The lock covers the app's window only. The home-screen widgets and the morning notification follow
// their own settings (Hide amounts, and the lock-screen notification setting).

package me.parjanya.fintrack.security

import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Coming back within this long doesn't lock again, so stepping out to Google's consent screen, the
 * share sheet or a notification and straight back isn't interrupted.
 */
private const val STAY_UNLOCKED_FOR_MS = 60_000L

/**
 * What may unlock the app: a strong biometric (Samsung's fingerprint sensor counts) or the phone's
 * PIN, pattern or password. Android 10 can't combine a strong biometric with the PIN in one prompt,
 * so there a weak one is allowed too.
 */
private val ALLOWED_AUTHENTICATORS: Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) BIOMETRIC_STRONG or DEVICE_CREDENTIAL else BIOMETRIC_WEAK or DEVICE_CREDENTIAL

/** True when this phone has a fingerprint, face or screen lock set up that can unlock FinTrack. */
fun canLockApp(context: Context): Boolean {
    return BiometricManager.from(context).canAuthenticate(ALLOWED_AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS
}

/**
 * Whether the app is locked right now, and why the last unlock didn't work. It lives in the view model,
 * so rotating the phone, folding it or switching dark mode (which make a new activity) doesn't lock it
 * again; a new process always starts locked.
 */
class AppLockState {
    private val timer = AppLockTimer()

    /** True while the lock screen should be up (when the lock is switched on). */
    var isLocked by mutableStateOf(true)
        private set

    /** Why the last try didn't work, shown on the lock screen; null when there's nothing to say. */
    var message by mutableStateOf<String?>(null)

    /** The app went out of sight (another app, the home screen, the screen turned off). */
    fun onAppHidden() = timer.onAppHidden()

    /** The app is showing again: lock it if it was away long enough. */
    fun onAppShown() {
        if (timer.shouldLockOnReturn()) isLocked = true
    }

    /** You were recognised (or the lock was switched off). */
    fun onUnlocked() {
        timer.onUnlocked()
        message = null
        isLocked = false
    }
}

/**
 * Remembers when the app left the screen, to decide whether it should be locked when it comes back.
 * Part of [AppLockState]; a new process always starts locked.
 */
class AppLockTimer {
    /** SystemClock.elapsedRealtime() when the app went out of sight; null while it's showing. */
    private var leftAt: Long? = null

    /** True until the first unlock in this process. */
    private var neverUnlocked = true

    fun onAppHidden() {
        leftAt = SystemClock.elapsedRealtime()
    }

    /** Called when the app shows again: true when it should ask to be unlocked. */
    fun shouldLockOnReturn(): Boolean {
        if (neverUnlocked) return true
        val hiddenSince = leftAt ?: return false
        leftAt = null
        return SystemClock.elapsedRealtime() - hiddenSince >= STAY_UNLOCKED_FOR_MS
    }

    fun onUnlocked() {
        neverUnlocked = false
        leftAt = null
    }
}

/**
 * Shows Android's unlock prompt over [activity].
 *
 * @param title what the prompt says at the top ("Unlock FinTrack")
 * @param onSuccess called once you've been recognised
 * @param onFailure called with a message when the prompt was dismissed or can't be used; null when
 *   you simply cancelled it (nothing needs saying then)
 */
fun showUnlockPrompt(activity: FragmentActivity, title: String, onSuccess: () -> Unit, onFailure: (String?) -> Unit) {
    val callback = object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()

        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
            val cancelled = errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                errorCode == BiometricPrompt.ERROR_CANCELED
            onFailure(if (cancelled) null else errString.toString())
        }
        // A finger that wasn't recognised: the prompt itself says so and lets you try again.
    }

    val promptInfo = BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setSubtitle("Use your fingerprint, face or screen lock")
        .setAllowedAuthenticators(ALLOWED_AUTHENTICATORS)
        .build()
    BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback).authenticate(promptInfo)
}
