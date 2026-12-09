// The one chant player for the whole app. It fetches a verse's recording (ChantFiles), plays it, and
// says which line is being chanted, so the verse at the foot of a page can highlight it.
//
// It lives as long as the app, not as long as a page: scrolling the verse off screen, rotating the phone
// or redrawing the page doesn't touch it. It stops when the person taps stop, asks for another verse,
// moves to a different page, or another app takes the sound (a call, music, a podcast).
// Only one chant plays at a time, and nothing starts until the person taps Listen.
//
// Everything here runs on the main thread; only the download is moved to an IO thread (in ChantFiles).

package me.parjanya.fintrack.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import me.parjanya.fintrack.core.verses.VerseChant
import me.parjanya.fintrack.core.verses.lineBeingChanted

/** Where the chant of one verse has got to. */
enum class ChantPhase {
    Idle,

    /** The recording is being fetched (the first time) or opened. */
    Loading,
    Playing,

    /** The first play needs the website and the phone couldn't reach it. */
    NeedsConnection,

    /** The website has no recording for this verse. */
    NoChant,

    /** The recording is there but couldn't be played: damaged, or another app (a call) holds the sound. */
    CouldNotPlay,
}

/** What the footer needs to draw: which verse the phase belongs to, and which of its lines is chanted. */
data class ChantState(
    val verseId: String? = null,
    val phase: ChantPhase = ChantPhase.Idle,
    /** The line being chanted, counting from 0; only meaningful while [phase] is Playing. */
    val line: Int = 0,
)

/** How often the highlighted line is checked while playing: about 20 times a second. */
private const val LINE_CHECK_MS = 50L

class ChantPlayer(context: Context) {
    private val appContext = context.applicationContext
    private val files = ChantFiles(appContext)
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val mutableState = MutableStateFlow(ChantState())
    val state: StateFlow<ChantState> = mutableState

    private var loadJob: Job? = null
    private var lineJob: Job? = null
    private var mediaPlayer: MediaPlayer? = null
    private var focusRequest: AudioFocusRequest? = null
    private var shownPageId: String? = null

    init {
        // Going to the background (Home, a locked screen) ends the chant, since nothing keeps the app
        // alive to finish it. The process-wide lifecycle waits a moment before it reports "stopped", so a
        // rotation, which recreates the activity, never trips it.
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStop(owner: LifecycleOwner) = stop()
            },
        )
    }

    /** The Listen button: starts the chant of [verseId], or stops it if it is already loading or playing. */
    fun toggle(verseId: String) {
        val current = mutableState.value
        val isActive = current.verseId == verseId && (current.phase == ChantPhase.Loading || current.phase == ChantPhase.Playing)
        stop()
        if (!isActive) start(verseId)
    }

    /** Stops whatever is loading or playing and clears any note about it. Safe to call when idle. */
    fun stop() {
        loadJob?.cancel()
        loadJob = null
        lineJob?.cancel()
        lineJob = null
        releasePlayer()
        mutableState.value = ChantState()
    }

    /**
     * Called with the id of the page now on screen. A different page stops the chant; the same page
     * showing again (a rotation brings the same id) leaves it playing.
     */
    fun pageShown(pageId: String) {
        val previous = shownPageId
        shownPageId = pageId
        if (previous != null && previous != pageId) stop()
    }

    private fun start(verseId: String) {
        mutableState.value = ChantState(verseId, ChantPhase.Loading)
        loadJob = scope.launch {
            when (val fetch = files.chantFor(verseId)) {
                is ChantFetch.Ready -> play(verseId, fetch)
                ChantFetch.NoChant -> mutableState.value = ChantState(verseId, ChantPhase.NoChant)
                ChantFetch.NeedsConnection -> mutableState.value = ChantState(verseId, ChantPhase.NeedsConnection)
            }
        }
    }

    private fun play(verseId: String, ready: ChantFetch.Ready) {
        // Music or a podcast pauses while the verse is chanted, and picks up again after.
        if (!takeAudioFocus()) {
            couldNotPlay(verseId)
            return
        }

        val player = MediaPlayer()
        mediaPlayer = player
        try {
            player.setAudioAttributes(chantAttributes)
            player.setDataSource(ready.file.path)
            player.setOnCompletionListener { stop() }
            player.setOnErrorListener { _, _, _ ->
                // A recording that fails to decode would fail every time: drop it so the next tap fetches it afresh.
                ready.file.delete()
                couldNotPlay(verseId)
                true
            }
            player.setOnPreparedListener {
                player.start()
                mutableState.value = ChantState(verseId, ChantPhase.Playing, line = 0)
                followLines(verseId, player, ready.chant)
            }
            player.prepareAsync()
        } catch (_: Exception) {
            // A recording that can't be opened (a damaged file): drop it so the next tap fetches it again.
            ready.file.delete()
            couldNotPlay(verseId)
        }
    }

    /** Lets go of everything and leaves a quiet note on this verse, so a failed tap is never silent. */
    private fun couldNotPlay(verseId: String) {
        stop()
        mutableState.value = ChantState(verseId, ChantPhase.CouldNotPlay)
    }

    /** Keeps the state's line in step with the recording until the chant ends or is stopped. */
    private fun followLines(verseId: String, player: MediaPlayer, chant: VerseChant) {
        lineJob = scope.launch {
            while (isActive) {
                val line = lineBeingChanted(chant, player.currentPosition / 1000.0)
                mutableState.value = ChantState(verseId, ChantPhase.Playing, line)
                delay(LINE_CHECK_MS)
            }
        }
    }

    private val chantAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    /** Asks for the sound for a short while. Losing it later (a call, another app) stops the chant. */
    private fun takeAudioFocus(): Boolean {
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(chantAttributes)
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) stop()
            }
            .build()
        focusRequest = request
        return audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    /** Lets go of the speaker and of the sound, so other apps' audio comes back. */
    private fun releasePlayer() {
        mediaPlayer?.let { player ->
            try {
                player.stop()
            } catch (_: IllegalStateException) {
                // Never started, or already stopped: either way it is still released next.
            }
            player.release()
        }
        mediaPlayer = null
        focusRequest?.let { request -> audioManager.abandonAudioFocusRequest(request) }
        focusRequest = null
    }
}
