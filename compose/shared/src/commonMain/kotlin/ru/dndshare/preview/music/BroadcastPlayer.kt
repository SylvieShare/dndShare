package ru.dndshare.preview.music

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*
import kotlin.math.abs
import kotlin.time.TimeSource

/** The anonymous screen must never fetch the account's library or persist a signed URL. */
@Composable
internal fun BroadcastPlayer(code: String) {
    val media = LocalMedia.current
    val service = LocalSpace.current.music
    var audible by remember(code) { mutableStateOf(false) }
    var error by remember(code) { mutableStateOf<String?>(null) }
    val deck = remember(code,media) { AudioMixer(media) }
    DisposableEffect(deck) { onDispose(deck::close) }
    LaunchedEffect(deck,audible) {
        if (!audible) { deck.close(); return@LaunchedEffect }
        var active: Long? = null
        var latest: Broadcast? = null
        var started = TimeSource.Monotonic.markNow()
        var lastCheck = started
        var first = true
        var following = false
        try {
            while (isActive) {
                if (first || lastCheck.elapsedNow().inWholeMilliseconds >= 3000) {
                    first = false
                    val snapshot = service.broadcast(code)
                    lastCheck = TimeSource.Monotonic.markNow()
                    if (snapshot == null || !snapshot.state.playing || snapshot.url == null || snapshot.state.trackId == null) {
                        deck.close()
                        active = null
                        latest = null
                        following = false
                    } else {
                        val state = snapshot.state
                        val changed = latest?.stamp != snapshot.stamp
                        if (changed) following = false
                        if (!following) {
                            if (active != state.trackId) {
                                deck.play(requireNotNull(snapshot.url),state.positionSec,state.volume,state.crossfadeDurSec)
                                active = state.trackId
                            } else if (deck.phase == AudioPhase.Playing && deck.duration > 0) {
                                val expected = state.offset(deck.duration)
                                if (abs(deck.seconds-expected) > 1.5) deck.seek(expected)
                            }
                            deck.volume(state.volume)
                        }
                        latest = snapshot
                        if (changed) started = lastCheck
                    }
                }
                deck.tick()
                val snapshot = latest
                if (deck.phase==AudioPhase.Paused) {
                    audible=false
                    error="Воспроизведение приостановлено. Включите звук снова."
                    break
                }
                if (deck.phase == AudioPhase.Failed ||
                    (deck.phase == AudioPhase.Loading && started.elapsedNow().inWholeSeconds > 20)) {
                    throw Problem(502,"Разрешите воспроизведение и попробуйте снова.")
                }
                if (snapshot != null && deck.phase == AudioPhase.Ended) {
                    val state = snapshot.state
                    if (state.loopMode == "track" && snapshot.url != null) {
                        started = TimeSource.Monotonic.markNow()
                        deck.play(requireNotNull(snapshot.url),0.0,state.volume,0f)
                    } else if (!following && snapshot.next != null && state.nextTrackId != null) {
                        started = TimeSource.Monotonic.markNow()
                        active = state.nextTrackId
                        following = true
                        deck.play(requireNotNull(snapshot.next),0.0,state.volume,0f)
                    }
                }
                delay(120)
            }
        } catch (e: Exception) {
            error = e.explanation()
            audible = false
        } finally { deck.close() }
    }
    ShareTextButton({ error = null; audible = !audible }) { Text(if (audible) "Выключить звук" else "Включить звук") }
    error?.let { ShareHint(it) }
}
