package com.damn.aisuper.modules.impl.audio

import android.content.ComponentName
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.damn.aisuper.modules.impl.platform.android.AndroidAppContextHolder
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

/**
 * Android [AudioPlayer] backed by Media3 [MediaController] and [AudioPlaybackService]
 * so playback continues in the background with system notification & lock-screen controls.
 */
class AndroidAudioPlayer(
    override val name: String
) : AudioPlayer {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(AudioPlayerState())
    override val state: StateFlow<AudioPlayerState> = _state.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val pendingActions = mutableListOf<(MediaController) -> Unit>()
    private var tickerJob: Job? = null
    private var released = false
    private var lastLoadedUrl: String? = null

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            syncFromController()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            syncFromController()
        }

        override fun onPlayerError(error: PlaybackException) {
            stopTicker()
            val message = friendlyErrorMessage(error)
            _state.update { it.copy(phase = "error", error = message) }
        }
    }

    init {
        ensureController()
    }

    override fun setMetadata(title: String?, subtitle: String?, artworkUrl: String?) {
        _state.update {
            it.copy(
                title = title ?: it.title,
                subtitle = subtitle ?: it.subtitle,
                artworkUrl = artworkUrl ?: it.artworkUrl
            )
        }
    }

    override fun load(url: String) {
        stopTicker()
        lastLoadedUrl = null
        _state.update {
            it.copy(
                sourceUrl = url,
                phase = "ready",
                positionMs = 0L,
                durationMs = null,
                error = null
            )
        }
        runOnController { ctrl ->
            if (_state.value.sourceUrl == url) {
                ctrl.setMediaItem(buildMediaItem(url, _state.value))
                lastLoadedUrl = url
                ctrl.prepare()
            }
        }
    }

    override fun play() {
        val snapshot = _state.value
        val url = snapshot.sourceUrl ?: return
        _state.update { it.copy(phase = "loading", error = null) }
        runOnController { ctrl ->
            val current = _state.value
            if (current.sourceUrl != url) return@runOnController
            if (lastLoadedUrl != url || ctrl.mediaItemCount == 0 || ctrl.playbackState == Player.STATE_IDLE) {
                ctrl.setMediaItem(buildMediaItem(url, current))
                lastLoadedUrl = url
                ctrl.prepare()
            }
            ctrl.play()
            startTicker()
            syncFromController()
        }
    }

    override fun pause() {
        stopTicker()
        runOnController { ctrl ->
            ctrl.pause()
            syncFromController(forcedPhase = "paused")
        }
    }

    override fun stop() {
        stopTicker()
        runOnController { ctrl ->
            ctrl.stop()
            ctrl.seekTo(0L)
            lastLoadedUrl = null
            _state.update {
                it.copy(
                    phase = if (it.sourceUrl == null) "idle" else "ready",
                    positionMs = 0L,
                    error = null
                )
            }
        }
    }

    override fun seek(positionMs: Long) {
        val safePos = positionMs.coerceAtLeast(0L)
        _state.update { it.copy(positionMs = safePos) }
        runOnController { ctrl ->
            ctrl.seekTo(safePos)
            syncFromController()
        }
    }

    override fun release() {
        released = true
        stopTicker()
        pendingActions.clear()
        val releaseBlock = {
            controller?.removeListener(listener)
            controller?.stop()
            controller = null
            controllerFuture?.let { MediaController.releaseFuture(it) }
            controllerFuture = null
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            releaseBlock()
        } else {
            mainHandler.post(releaseBlock)
        }
        scope.cancel()
    }

    private fun ensureController() {
        val context = AndroidAppContextHolder.appContext ?: return
        if (controllerFuture != null || released) return
        val sessionToken = SessionToken(context, ComponentName(context, AudioPlaybackService::class.java))
        val future = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture = future
        future.addListener({
            if (released) {
                MediaController.releaseFuture(future)
                return@addListener
            }
            runCatching { future.get() }
                .onSuccess { ctrl ->
                    controller = ctrl
                    ctrl.addListener(listener)
                    val actions = pendingActions.toList()
                    pendingActions.clear()
                    actions.forEach { it(ctrl) }
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(phase = "error", error = err.message ?: "Unable to connect to audio service")
                    }
                }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun runOnController(action: (MediaController) -> Unit) {
        val execute = {
            if (!released) {
                val ctrl = controller
                if (ctrl != null) {
                    action(ctrl)
                } else {
                    pendingActions.add(action)
                    ensureController()
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            execute()
        } else {
            mainHandler.post(execute)
        }
    }

    private fun buildMediaItem(url: String, state: AudioPlayerState): MediaItem {
        val metadataBuilder = MediaMetadata.Builder()
        state.title?.takeIf { it.isNotBlank() }?.let { metadataBuilder.setTitle(it) }
        state.subtitle?.takeIf { it.isNotBlank() }?.let { metadataBuilder.setArtist(it) }
        state.artworkUrl
            ?.takeIf { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
            ?.let { metadataBuilder.setArtworkUri(Uri.parse(it)) }
        return MediaItem.Builder()
            .setUri(url)
            .setMediaMetadata(metadataBuilder.build())
            .build()
    }

    private fun startTicker() {
        stopTicker()
        tickerJob = scope.launch {
            while (isActive) {
                delay(500.milliseconds)
                syncFromController()
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun syncFromController(forcedPhase: String? = null) {
        val ctrl = controller ?: return
        val rawDuration = ctrl.duration
        val durationMs = if (rawDuration == C.TIME_UNSET || rawDuration <= 0L) null else rawDuration
        val positionMs = ctrl.currentPosition.coerceAtLeast(0L)
        val hasSource = _state.value.sourceUrl != null
        val mappedPhase = forcedPhase ?: when (ctrl.playbackState) {
            Player.STATE_BUFFERING -> "loading"
            Player.STATE_READY -> if (ctrl.isPlaying) "playing" else "paused"
            Player.STATE_ENDED -> if (hasSource) "ready" else "idle"
            Player.STATE_IDLE -> if (_state.value.phase == "error") "error" else if (hasSource) "ready" else "idle"
            else -> "idle"
        }

        if (mappedPhase == "playing" || mappedPhase == "loading") {
            if (tickerJob == null) startTicker()
        } else {
            stopTicker()
        }

        _state.update { current ->
            current.copy(
                phase = mappedPhase,
                positionMs = positionMs,
                durationMs = durationMs
            )
        }
    }

    private fun friendlyErrorMessage(error: PlaybackException): String {
        val causes = generateSequence<Throwable>(error) { it.cause }.toList()
        val isCleartextBlocked = causes.any {
            val msg = it.message.orEmpty()
            msg.contains("Cleartext HTTP", ignoreCase = true) ||
                msg.contains("not permitted by network security policy", ignoreCase = true)
        }
        return if (isCleartextBlocked) {
            "Cleartext HTTP stream blocked by network policy (${error.errorCodeName})"
        } else {
            error.message ?: error.errorCodeName
        }
    }
}
