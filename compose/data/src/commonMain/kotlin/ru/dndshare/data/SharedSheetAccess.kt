package ru.dndshare.data

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

private const val RECHECK_MS=30_000L

/** Called only while a foreign sheet or its print preview is visible. The first
 * GET already authorized it. Resuming a window requires an immediate new check. */
suspend fun Characters.awaitSharedChange(id:String,version:Long,onResume:Boolean) {
    if (!onResume) delay(RECHECK_MS)
    while (true) {
        try {
            if (sharedVersion(id)!=version) return
        } catch (failure:Exception) {
            failure.explanation()
            if (failure is Problem && failure.status in setOf(401,403,404)) throw failure
            currentCoroutineContext().ensureActive()
        }
        delay(RECHECK_MS)
    }
}
