package ru.dndshare.preview

import kotlinx.coroutines.*
import kotlin.test.*

class ArtworkMemoryTest {
    @Test fun oneDecodeSurvivesNavigationAndServesTheNextScreen() = runBlocking {
        val cache = ArtworkMemory<String>(this) { 1L }
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val list = launch {
            cache.load("hero", character = true) {
                started.complete(Unit)
                release.await()
                "portrait"
            }
        }
        started.await()
        list.cancelAndJoin()
        val sheet = async(start = CoroutineStart.UNDISPATCHED) {
            cache.load("hero") { error("duplicate request") }
        }
        release.complete(Unit)
        assertEquals("portrait", sheet.await())
        assertEquals("portrait", cache.peek("hero"))
    }

    @Test fun boundedPoolsKeepPortraitsIndependentOfCatalogueTraffic() = runBlocking {
        val cache = ArtworkMemory<String>(this, iconBytes = 2L, faceBytes = 2L) { it.length.toLong() }
        cache.load("hero", character = true) { "ab" }
        for (key in listOf("1", "2", "1", "3")) cache.load(key) { key }
        assertNull(cache.peek("2"))
        assertEquals("1", cache.peek("1"))
        assertEquals("ab", cache.peek("hero"))
        assertEquals("xyz", cache.load("large", character = true) { "xyz" })
        assertNull(cache.peek("large"))
        assertEquals("ab", cache.peek("hero"))
        cache.clear()
        assertNull(cache.peek("hero"))
        assertNull(cache.peek("3"))
    }

    @Test fun failedLoadsRetryAndClearDiscardsUnfinishedWork() = runBlocking {
        val cache = ArtworkMemory<String>(this) { 1L }
        assertNull(cache.load("icon") { error("offline") })
        assertEquals("fresh", cache.load("icon") { "fresh" })
        val started = CompletableDeferred<Unit>()
        val pending = launch { cache.load("other") { started.complete(Unit); awaitCancellation() } }
        started.await()
        cache.clear()
        pending.join()
        assertNull(cache.peek("other"))
        assertEquals("new", cache.load("other") { "new" })
    }
}
