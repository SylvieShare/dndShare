package ru.dndshare.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Workspaces may overlap during activity recreation. Share only a completion
 * signal, never sheet data. Each waiter re-reads the durable queue under its
 * own account checks. A different account revision or sheet never waits. */
internal class SheetDeliveries {
    private val active = MutableStateFlow<Map<Pair<Int,String>,CompletableDeferred<Unit>>>(emptyMap())

    suspend fun <T> exclusive(revision: Int, id: String, work: suspend () -> T): T {
        val key = revision to id
        val done = CompletableDeferred<Unit>()
        while (true) {
            currentCoroutineContext().ensureActive()
            val snapshot = active.value
            val previous = snapshot[key]
            if (previous != null) previous.await()
            else if (active.compareAndSet(snapshot, snapshot + (key to done))) break
        }
        try {
            return work()
        } finally {
            active.update { it - key }
            done.complete(Unit)
        }
    }
}
