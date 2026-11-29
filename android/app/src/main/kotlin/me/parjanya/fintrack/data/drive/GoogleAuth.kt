// Signing in with Google, for read-only access to your Drive.
//
// FinTrack never sees a password and keeps no long-lived key. Google Play services on the phone holds
// the permission you gave; each time the app needs to read Drive it asks Play services for a
// short-lived access token (about an hour). The first time, Google shows its consent screen.
//
// For this to work, the FinTrack project in Google Cloud needs an "Android" OAuth client for this
// app's package name and signing key. android/README.md walks through it.

package me.parjanya.fintrack.data.drive

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.tasks.await

/** Reading: FinTrack can look at your Drive. Always asked for. */
private const val DRIVE_READONLY_SCOPE = "https://www.googleapis.com/auth/drive.readonly"

/**
 * Saving notes: FinTrack can create files, and change or trash only the files it created itself. It can't
 * see anything new or touch the database. Asked for only once you write a note (see data/Notes.kt).
 */
private const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"

/** What came of asking for an access token. */
sealed interface AccessTokenResult {
    /** Here is a token; it works for about an hour. */
    data class Granted(val token: String) : AccessTokenResult

    /** Google needs to show its consent screen first. Launch [consentScreen], then call [GoogleAuth.accessTokenFromConsent]. */
    data class NeedsConsent(val consentScreen: PendingIntent) : AccessTokenResult

    /** It didn't work; [message] says why in plain words. */
    data class Failed(val message: String) : AccessTokenResult
}

class GoogleAuth(private val context: Context) {
    private val readRequest = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(DRIVE_READONLY_SCOPE)))
        .build()

    private val readAndSaveRequest = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(DRIVE_READONLY_SCOPE), Scope(DRIVE_FILE_SCOPE)))
        .build()

    /**
     * Asks for an access token. Once you have given consent this answers straight away with no screen
     * shown, which is how the 5 am sync works while the app is closed.
     *
     * @param canSave also ask for permission to save notes (the first time, Google asks you once)
     */
    suspend fun accessToken(canSave: Boolean = false): AccessTokenResult {
        return try {
            val request = if (canSave) readAndSaveRequest else readRequest
            val result = Identity.getAuthorizationClient(context).authorize(request).await()
            val consentScreen = result.pendingIntent
            val token = result.accessToken
            when {
                result.hasResolution() && consentScreen != null -> AccessTokenResult.NeedsConsent(consentScreen)
                token != null -> AccessTokenResult.Granted(token)
                else -> AccessTokenResult.Failed("Google didn't return an access token.")
            }
        } catch (problem: ApiException) {
            AccessTokenResult.Failed(describe(problem))
        }
    }

    /** Reads the token out of what the consent screen sent back. */
    fun accessTokenFromConsent(consentResult: Intent?): AccessTokenResult {
        return try {
            val result = Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(consentResult)
            val token = result.accessToken
            if (token != null) AccessTokenResult.Granted(token) else AccessTokenResult.Failed("Google didn't return an access token.")
        } catch (problem: ApiException) {
            AccessTokenResult.Failed(describe(problem))
        }
    }

    /**
     * Throws away a token Drive has refused, so the next [accessToken] fetches a fresh one instead of
     * handing back the same stale token from Play services' cache.
     */
    suspend fun forgetToken(token: String) {
        try {
            Identity.getAuthorizationClient(context).clearToken(ClearTokenRequest.builder().setToken(token).build()).await()
        } catch (_: ApiException) {
            // Nothing to do: the worst case is one more refused request.
        }
    }

    /** Google's error codes in plain words. */
    private fun describe(problem: ApiException): String = when (problem.statusCode) {
        CommonStatusCodes.CANCELED -> "Sign-in was cancelled."
        CommonStatusCodes.NETWORK_ERROR -> "No connection. Check the internet and try again."
        // What Google answers when no Android OAuth client matches this app's package name and signing key.
        CommonStatusCodes.DEVELOPER_ERROR ->
            "Google doesn't recognise this app yet. Add an Android OAuth client for me.parjanya.fintrack in Google Cloud (see android/README.md)."
        else -> "Google sign-in failed (code ${problem.statusCode})."
    }
}
