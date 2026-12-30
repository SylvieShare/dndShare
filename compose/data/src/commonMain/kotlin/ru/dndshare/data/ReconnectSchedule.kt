package ru.dndshare.data

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest

/**
 * One timer per workspace. The first queued edit wakes an idle timer. Further edits cannot
 * postpone a probe or keep an unreachable server on the shortest interval.
 */
internal class ReconnectSchedule {
    private val work=MutableStateFlow(false)

    fun queued() { work.value=true }

    suspend fun run(fast:Boolean,indexed:suspend ()->Boolean,check:()->Unit) {
        if (!fast) {
            while (true) { delay(60_000);check() }
        }
        // Only read the account-scoped indexes. Do not load maps or sheet documents to schedule a check.
        if (!work.value) try {
            if (indexed()) queued()
        } catch (error:Exception) {
            error.explanation() // Propagate cancellation. A broken index must not prevent reauthentication.
        }
        work.collectLatest { pending ->
            var interval=if (pending) 5_000L else 60_000L
            while (true) {
                delay(interval)
                check()
                interval=(interval*2).coerceAtMost(60_000L)
            }
        }
    }
}
