package ru.dndshare.data

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

internal fun Problem.temporaryMusicFailure() = status in setOf(0,408,429) || status in 500..599

/** One controller per session. A pending notification refers to the live clock, never a
 * serialized URL or an old position. A later pause/seek supersedes a failed write. */
class MusicDelivery {
    private val changes = Channel<Unit>(Channel.CONFLATED)
    fun changed() { changes.trySend(Unit) }
    fun close() { changes.close() }

    suspend fun run(
        current: () -> SoundState?,
        save: suspend (SoundState) -> Unit,
        report: (Problem?, Boolean) -> Unit,
    ) {
        for (signal in changes) {
            var backoff = 1000L
            while (currentCoroutineContext().isActive) {
                val snapshot = current() ?: break
                try {
                    save(snapshot)
                    report(null,false)
                    break
                } catch (e: Problem) {
                    val retry = e.temporaryMusicFailure() && backoff <= 8000L
                    report(e,retry)
                    if (!retry) break
                    val next = withTimeoutOrNull(backoff) { changes.receiveCatching().isSuccess }
                    if (next == false) return
                    backoff = if (next == true) 1000L else backoff * 2
                }
            }
        }
    }
}
