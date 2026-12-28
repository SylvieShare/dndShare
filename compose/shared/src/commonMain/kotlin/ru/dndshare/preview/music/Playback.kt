package ru.dndshare.preview.music

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import kotlin.math.max
import kotlin.time.TimeSource
import kotlinx.serialization.json.JsonPrimitive

internal class Playback(
    private val service: Music, media: Media, val view: SessionView?, private val scope: CoroutineScope,
) {
    private val mixer = AudioMixer(media)
    private var queue: List<Track> = emptyList()
    val currentName get() = queue.firstOrNull { it.id==state.trackId }?.name
    private var opening: Job? = null
    private var loadedId: Long? = null
    private val updates = MusicDelivery()
    var transmission by mutableStateOf<String?>(null)
        private set
    var retryAvailable by mutableStateOf(false)
        private set
    var setupFailed by mutableStateOf(false)
        private set
    private var transitioning = false
    private var revision = 0
    private var opened = TimeSource.Monotonic.markNow()
    var state by mutableStateOf(SoundState())
        private set
    var duration by mutableDoubleStateOf(0.0)
        private set
    var phase by mutableStateOf(AudioPhase.Idle)
        private set
    var error by mutableStateOf<String?>(null)
    var ready by mutableStateOf(view == null)
        private set
    var muted by mutableStateOf(false)
        private set
    var broadcasting by mutableStateOf(false)
        private set
    fun broadcast(value: Boolean) { broadcasting = value; mixer.volume(output) }
    private val output get() = if (muted || broadcasting) 0f else state.volume

    suspend fun setup() {
        val session = view ?: return
        setupFailed = false
        error = null
        try {
            val saved = service.state(session)
            val album = saved.albumId
            if (album != null) queue = service.tracks(album)
            val length = queue.firstOrNull { it.id == saved.trackId }?.durationSec?.toDouble() ?: 0.0
            duration = length
            state = saved.copy(playing = false,positionSec = saved.offset(length))
            ready = true
        } catch (e: Exception) {
            error = e.explanation()
            setupFailed = true
        }
    }

    private fun publish() {
        if (view != null && ready && phase != AudioPhase.Loading) updates.changed()
    }

    suspend fun synchronize() {
        val session = view ?: return
        updates.run(
            current = {
                if (!ready || phase == AudioPhase.Loading) null
                else if (state.playing && mixer.phase == AudioPhase.Playing) state.copy(positionSec=mixer.seconds)
                else state
            },
            save = { service.save(session,it) },
        ) { problem, retrying ->
            val lost = problem?.status in setOf(401,403,404)
            retryAvailable = problem != null && !retrying && !lost
            transmission = when {
                problem == null -> null
                retrying -> "Восстанавливаем связь с плеером сессии…"
                lost -> requireNotNull(problem).explanation()
                else -> "Состояние плеера не передано. " + problem.explanation()
            }
            if (lost) {
                ready=false
                stop()
                state=SoundState()
                queue=emptyList()
                setupFailed=true
            }
        }
    }

    fun retry() {
        if (setupFailed) {
            setupFailed=false
            transmission=null
            scope.launch { setup() }
        } else if (retryAvailable) publish()
    }

    fun queue(track: Track?) {
        state = state.copy(nextTrackId = track?.id)
        publish()
    }
    fun albumOrder(albumId: Long, tracks: List<Track>) {
        if (state.albumId == albumId) queue = tracks
    }
    fun repeating() {
        state = state.copy(loopMode = if (state.loopMode == "track") "album" else "track")
        publish()
    }
    fun fade(value: Float) {
        state = state.copy(crossfadeDurSec = value.coerceIn(0f,15f))
        publish()
    }
    fun level(value: Float, commit: Boolean = true) {
        state = state.copy(volume = value.coerceIn(0f,1f))
        mixer.volume(output)
        if (commit) publish()
    }
    fun mute() { muted = !muted; mixer.volume(output) }
    fun seek(value: Double) {
        if (duration <= 0.0) return
        val time = value.coerceIn(0.0,duration)
        if (loadedId == state.trackId) mixer.seek(time)
        state = state.copy(positionSec = time)
        publish()
    }

    fun play(track: Track, tracks: List<Track>, album: Album?) {
        if (!ready) return
        queue = tracks
        open(track.id,album?.id,0.0,manual = true)
    }

    private fun open(id: Long, albumId: Long?, position: Double, manual: Boolean) {
        opening?.cancel()
        val token = ++revision
        error = null
        phase = AudioPhase.Loading
        state = state.copy(trackId = id, albumId = albumId, positionSec = position, playing = false)
        duration = queue.firstOrNull { it.id == id }?.durationSec?.toDouble() ?: 0.0
        opened = TimeSource.Monotonic.markNow()
        opening = scope.launch {
            try {
                val url = service.url(id,view)
                if (token != revision) return@launch
                val fade = if (loadedId == id) 0f else state.crossfadeDurSec
                mixer.play(url,position,output,fade)
                loadedId = id
                state = state.copy(trackId = id,albumId = albumId,positionSec = position,playing = false,
                    nextTrackId = state.nextTrackId?.takeUnless { manual || it == id })
                transitioning = true
            } catch (e: Exception) {
                val reason = e.explanation()
                if (token == revision) {
                    error = reason
                    stop()
                }
            }
        }
    }

    fun toggle() {
        if (phase == AudioPhase.Playing) {
            mixer.pause()
            phase = AudioPhase.Paused
            state = state.copy(playing = false, positionSec = mixer.seconds)
            publish()
        } else if (phase == AudioPhase.Paused && state.trackId == loadedId) {
            mixer.resume()
            transitioning = true
        } else state.trackId?.let { open(it,state.albumId,state.positionSec,manual = false) }
    }

    private fun next(automatic: Boolean): Long? = when {
        state.nextTrackId != null -> state.nextTrackId
        automatic && state.loopMode == "track" -> state.trackId
        automatic && state.albumId == null -> null
        else -> state.adjacent(queue,1)
    }

    fun skip(direction: Int) {
        val id = if (direction > 0) next(false) else state.adjacent(queue,-1)
        if (id != null) open(id,state.albumId,0.0,manual = false)
    }

    suspend fun observe() {
        while (currentCoroutineContext().isActive) {
            delay(if (phase == AudioPhase.Playing || transitioning) 90 else 280)
            if (opening?.isActive == true || loadedId == null) continue
            mixer.tick()
            if (mixer.phase == AudioPhase.Loading && phase != AudioPhase.Loading) opened = TimeSource.Monotonic.markNow()
            phase = mixer.phase
            when (phase) {
                AudioPhase.Loading -> if (opened.elapsedNow().inWholeSeconds > 30) {
                    error = "Трек не загрузился. Повторите попытку."
                    stop()
                }
                AudioPhase.Failed -> { error = "Не удалось воспроизвести трек. Попробуйте ещё раз."; stop() }
                AudioPhase.Playing -> {
                    if (mixer.duration > 0) duration = mixer.duration
                    val position = max(0.0,mixer.seconds)
                    state = state.copy(playing = true,positionSec = position)
                    if (transitioning) { transitioning = false; publish() }
                    val following = next(true)
                    if (following != null && following != loadedId && state.crossfadeDurSec > 0 &&
                        duration > 0.0 && position >= duration - minOf(state.crossfadeDurSec.toDouble(),duration*.4))
                        open(following,state.albumId,0.0,manual = false)
                }
                AudioPhase.Paused -> {
                    if (state.playing || transitioning) {
                        transitioning=false
                        mixer.pause()
                        state=state.copy(playing=false,positionSec=mixer.seconds)
                        publish()
                    }
                }
                AudioPhase.Ended -> {
                    val following = next(true)
                    if (following == null) stop() else open(following,state.albumId,0.0,manual = false)
                }
                else -> Unit
            }
        }
    }

    fun stop() {
        revision++
        opening?.cancel()
        transitioning = false
        loadedId = null
        mixer.close()
        phase = AudioPhase.Idle
        state = state.copy(playing = false,positionSec = 0.0)
        publish()
    }

    fun close() {
        revision++
        opening?.cancel()
        mixer.close()
        updates.close()
    }
}

@Composable
internal fun rememberPlayback(view: SessionView?): Playback {
    val service = LocalSpace.current.music
    val media = LocalMedia.current
    val scope = rememberCoroutineScope()
    val controller = remember(service,media,view?.session?.uuid,view?.myRole) { Playback(service,media,view,scope) }
    DisposableEffect(controller) { onDispose(controller::close) }
    val sessions = LocalSpace.current.sessions
    LaunchedEffect(controller) { controller.setup() }
    // A broadcast uses the master's clock but plays through the public output only.
    val hasTrack = controller.state.trackId != null
    LaunchedEffect(controller, hasTrack) {
        if (view == null) return@LaunchedEffect
        while (true) {
            try { controller.broadcast(sessions.presentation(view)["broadcastMusic"] == JsonPrimitive(true)) }
            catch (e: Exception) { e.explanation() }
            if (!hasTrack) break
            delay(4000)
        }
    }
    LaunchedEffect(controller) { controller.observe() }
    LaunchedEffect(controller) { controller.synchronize() }
    return controller
}
