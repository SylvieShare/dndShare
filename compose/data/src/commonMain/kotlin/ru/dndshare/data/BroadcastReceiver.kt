package ru.dndshare.data

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlin.math.abs
import kotlin.time.TimeSource

/** The display uses only the anonymous projection. Polls must not stall the mixer:
 * a slow response during a crossfade would otherwise leave both channels playing. */
class BroadcastReceiver(factory: AudioFactory) {
    private val deck = AudioMixer(factory)
    private val notifications = Channel<Unit>(Channel.CONFLATED)
    fun invalidate() { notifications.trySend(Unit) }
    private var active: Long? = null
    private var latest: Broadcast? = null
    private var following = false
    private var started = TimeSource.Monotonic.markNow()

    fun close() {
        deck.close()
        active = null
        latest = null
        following = false
    }

    private fun start(id: Long, url: String, state: SoundState, offset: Double, age: Double) {
        started = TimeSource.Monotonic.markNow()
        deck.play(url,offset,state.volume,state.crossfadeDurSec,age)
        active = id
    }

    internal fun accept(snapshot: Broadcast?) {
        val state = snapshot?.state
        val id = state?.trackId
        if (snapshot?.url == null || state == null || !state.playing || id == null) {
            close()
            return
        }
        if (latest?.stamp != snapshot.stamp || latest?.state?.trackId != id) following = false
        if (!following) {
            if (active != id) {
                start(id,snapshot.url,state,state.positionSec,snapshot.ageSec)
            } else if (deck.phase == AudioPhase.Playing && deck.duration > 0) {
                val expected = state.offset(deck.duration)
                if (abs(deck.seconds-expected) > 1.5) deck.seek(expected)
            } else if (deck.phase == AudioPhase.Ended && state.positionSec < deck.duration - .05) {
                start(id,snapshot.url,state,state.positionSec,snapshot.ageSec)
            }
            deck.volume(state.volume)
        }
        latest = snapshot
    }

    internal fun tick() {
        deck.tick()
        val snapshot = latest ?: return
        when (deck.phase) {
            AudioPhase.Paused -> throw Problem(409,"Воспроизведение приостановлено. Включите звук снова.")
            AudioPhase.Failed -> throw Problem(502,"Разрешите воспроизведение и попробуйте снова.")
            AudioPhase.Loading -> if (started.elapsedNow().inWholeSeconds > 20)
                throw Problem(502,"Трек не загрузился. Включите звук снова.")
            AudioPhase.Ended -> {
                val state = snapshot.state
                if (!following && state.nextTrackId != null && snapshot.next != null) {
                    following = true
                    start(state.nextTrackId,snapshot.next,state,0.0,0.0)
                } else if (!following && state.loopMode=="track" && snapshot.url != null && state.trackId != null) {
                    start(state.trackId,snapshot.url,state,0.0,0.0)
                }
            }
            else -> Unit
        }
    }

    suspend fun listen(fetch: suspend () -> Broadcast?, reconnecting: (Boolean) -> Unit) {
        try {
            coroutineScope {
                launch {
                    notifications.tryReceive()
                    var retry = 1000L
                    while (isActive) {
                        try {
                            // Null is a valid disabled projection, distinct from timeout.
                            withTimeoutOrNull(8000L) { accept(fetch()); true }
                                ?: throw Problem(408,"Проверка трансляции заняла слишком много времени.")
                            reconnecting(false)
                            retry = 1000L
                            withTimeoutOrNull(3000L) { notifications.receive() }
                        } catch (e: Problem) {
                            close()
                            if (!e.temporaryMusicFailure()) throw e
                            reconnecting(true)
                            delay(retry)
                            retry = minOf(retry*2,8000L)
                        }
                    }
                }
                while (isActive) {
                    tick()
                    delay(if (latest == null) 250L else 60L)
                }
            }
        } finally { close() }
    }
}
