package ru.dndshare.data

import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class ArtworkCacheTest {
    private val id = "00000000-0000-0000-0000-000000000023"
    private val path = "/api/maps/models/$id/lod?sha=" + "a".repeat(64)
    private val url = "https://storage.yandexcloud.net/dndshare/system-item-media/v1/items/3/icon/image.webp"
    private val png = byteArrayOf(1,2,3)

    @Test fun visibleHandbookArtDoesNotWaitForPersistenceOrReviveClearedSlots() = runTest {
        val storage = Memory()
        val cache = ArtworkCache(storage)
        val pending = mutableListOf<suspend () -> Unit>()
        suspend fun load(bytes: ByteArray) =
            cache.handbook(url, { bytes }, { pending.add(it) }) { it }
        assertContentEquals(png, load(png))
        assertEquals(1, pending.size)
        val newer = byteArrayOf(8,9)
        assertContentEquals(newer, load(newer))
        pending.removeLast().invoke()
        pending.removeLast().invoke()
        assertContentEquals(newer, ArtworkCache(storage).handbook(url, { error("offline") }) { it })
        cache.clear()
        assertContentEquals(png, load(png))
        cache.clear()
        pending.single().invoke()
        assertContentEquals(newer, cache.handbook(url, { newer }) { it })
    }

    @Test fun dictionaryAdoptsVisibleBytesWhileSlotWriteIsQueued() = runTest {
        val storage = Memory()
        val cache = ArtworkCache(storage)
        val pending = mutableListOf<suspend () -> Unit>()
        var downloads = 0
        val icons = (1..6).map { "/api/storage/images/950$it" }
        for (address in icons) {
            cache.handbook(address, { downloads++; png }, { pending.add(it) }) { it }
        }
        assertTrue(cache.syncDictionaryIcons(icons, { downloads++; png }) { it.contentEquals(png) })
        assertEquals(6, downloads)
        for (address in icons) {
            assertContentEquals(png, ArtworkCache(storage).handbook(address, { error("offline") }) { it })
        }
        for (write in pending) write()
    }

    @Test fun delayedSlotWriteDoesNotBlockAnotherVisibleIcon() = runTest {
        val storage = Memory()
        val writing = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val cache = ArtworkCache(object : LocalStore by storage {
            override suspend fun replace(key: String, expected: String?, value: String?): Boolean {
                writing.complete(Unit)
                resume.await()
                return storage.replace(key, expected, value)
            }
        })
        val first = async { cache.handbook(url, { png }) { it } }
        writing.await()
        try {
            val next = withTimeout(1000) {
                cache.handbook("/api/storage/images/9201", { png }, deferWrite = {}) { it }
            }
            assertContentEquals(png, next)
        } finally {
            resume.complete(Unit)
        }
        assertContentEquals(png, first.await())
    }

    @Test fun modelThumbnailsAreVersionedAndPrivate()=runTest {
        val storage=Memory()
        val address=path.replace("/lod?","/preview?")
        val first=ArtworkCache(storage)
        first.preview(address,{png}) { it }
        val again=ArtworkCache(storage)
        assertContentEquals(png,again.preview(address,{error("offline")}) { it })
        val next=address.dropLast(1)+"f"
        val bytes=byteArrayOf(7,8)
        assertContentEquals(bytes,again.preview(next,{bytes}) { it })
        val count=storage.rows.size
        for (invalid in listOf(address.substringBefore('?'),address+"&x=1",address.replace("/maps/models/","/public/sessions/DEMO/map-models/"))) {
            again.preview(invalid,{png}) { it }
            assertEquals(count,storage.rows.size)
        }
        again.clear()
        assertTrue(storage.rows.isEmpty())
    }

    @Test fun onlyAllowedAssetsSurviveRestartAndAllAreClearedOnLogout() = runTest {
        val storage = Memory()
        val client = Client(Transport { address,_,_ ->
            if (address == "/api/user/checkAuth") alice else Response(204)
        },storage)
        fun cache() = client.workspace(client.account.state.value).artwork
        cache().handbook(url,{ png }) { it }
        assertTrue(storage.rows.isEmpty())
        client.account.restore()
        val assets = cache()
        val display = path.replace("/maps/models/","/public/sessions/DEMO/map-models/")
        assets.model(display,{png}) { it }
        for (unsafe in listOf("/api/user/checkAuth","/api/error-reports/1/image",url+"?token=abc",
            url+"/../secret.png", "https://storage.yandexcloud.net/other/images/$id.png")) {
            assets.handbook(unsafe,{ png }) { it }
        }
        assertTrue(storage.rows.keys.none { "art:" in it })
        assets.model(path,{ png }) { it }
        assets.handbook(url,{ png }) { it }
        assertContentEquals(png,cache().model(path,{ error("offline") }) { it })
        assertContentEquals(png,cache().handbook(url,{ error("offline") }) { it })
        assertEquals(2,storage.rows.keys.count { it.startsWith("account:7:art:") })
        assertFailsWith<IllegalStateException> {
            cache().model(path.dropLast(1)+"f",{ error("new version offline") }) { it }
        }
        client.account.logout()
        assertTrue(storage.rows.keys.none { "art:" in it })
        assertFailsWith<CancellationException> { assets.handbook(url,{ png }) { it } }
    }

    @Test fun collisionsAndQuotaFailuresDoNotBreakViewerOrLoseDrafts() = runTest {
        val storage = Memory()
        val assets = ArtworkCache(storage)
        val a = url.replace("image.webp","Aa.webp")
        val b = url.replace("image.webp","BB.webp")
        assertEquals(a.hashCode(),b.hashCode())
        assets.handbook(a,{ png }) { it }
        assertEquals(5,assets.handbook(b,{ byteArrayOf(5) }) { it.first().toInt() })
        assertEquals(1,storage.rows.size)
        storage.rows[storage.rows.keys.single()] = b + "\n%broken%"
        assertContentEquals(png,assets.handbook(b,{ png }) { it })
        storage.rows["sheet:hero"] = "draft"
        assets.clear()
        assertEquals(mapOf("sheet:hero" to "draft"),storage.rows)
        assets.handbook(url,{ ByteArray(140*1024) }) { it.size }
        assets.model(path,{ png }) { null as Int? }
        assertEquals(1,storage.rows.size)
        val full = ArtworkCache(object : LocalStore by storage {
            override suspend fun replace(key: String, expected: String?, value: String?): Boolean = error("Quota")
        })
        assertContentEquals(png,full.handbook(url,{ png }) { it })
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val load = async { assets.model(path,{ started.complete(Unit); finish.await(); png }) { it } }
        started.await()
        assets.clear()
        finish.complete(Unit)
        assertContentEquals(png,load.await())
        assertEquals(1,storage.rows.size)
    }

    @Test fun sheetAndBackgroundSyncShareOneReadInEitherOrder()=runTest {
        for (backgroundFirst in listOf(false,true)) {
            val storage=Memory()
            val cache=ArtworkCache(storage)
            val bytes=ByteArray(160*1024) { 7 }
            val ready=CompletableDeferred<Unit>()
            val finish=CompletableDeferred<Unit>()
            var calls=0
            suspend fun load():ByteArray {
                calls++
                ready.complete(Unit)
                finish.await()
                return bytes
            }
            fun show()=async(start=CoroutineStart.UNDISPATCHED) {
                val result=cache.handbook("https://dndshare.ru/api/storage/images/9501",::load) { it.size }
                assertEquals(bytes.size,result)
            }
            fun sync()=async(start=CoroutineStart.UNDISPATCHED) {
                assertTrue(cache.syncDictionaryIcons(listOf("/api/storage/images/9501"),{load()}) { it.size==bytes.size })
            }
            val first=if(backgroundFirst) sync() else show()
            ready.await()
            val next=if(backgroundFirst) show() else sync()
            yield()
            finish.complete(Unit)
            first.await()
            next.await()
            assertEquals(1,calls)
            assertEquals(bytes.size,ArtworkCache(storage).handbook("/api/storage/images/9501",{error("offline")}) { it.size })
        }
    }

    @Test fun cancelledReadersNeverBlockOthersOrReuseAResultAcrossClear()=runTest {
        val storage=Memory()
        val assets=ArtworkCache(storage)
        val first=async(start=CoroutineStart.UNDISPATCHED) {
            assets.handbook(url,{awaitCancellation()}) { it.size }
        }
        val remaining=async(start=CoroutineStart.UNDISPATCHED) {
            assets.handbook(url,{png}) { it }
        }
        first.cancelAndJoin()
        assertContentEquals(png,remaining.await())
        assets.clear()

        val finish=CompletableDeferred<Unit>()
        val pending=async(start=CoroutineStart.UNDISPATCHED) {
            assets.handbook(url,{finish.await();png}) { it }
        }
        val waiting=async(start=CoroutineStart.UNDISPATCHED) {
            assets.handbook(url,{error("stale waiter must not refetch")}) { it }
        }
        assets.clear()
        val newer=byteArrayOf(9)
        assertContentEquals(newer,assets.handbook(url,{newer}) { it })
        finish.complete(Unit)
        pending.await()
        assertFailsWith<CancellationException> { waiting.await() }
        assertContentEquals(newer,assets.handbook(url,{error("cache overwritten")}) { it })
    }

    @Test fun dictionaryIconsAreDurableIndependentAndPruned() = runTest {
        val storage = Memory()
        val assets = ArtworkCache(storage)
        val a = url.replace("image.webp", "Aa.webp")
        val b = url.replace("image.webp", "BB.webp")
        assertEquals(a.hashCode(), b.hashCode())
        val fetched = mutableListOf<String>()
        val download: suspend (String) -> ByteArray = {
            fetched += it
            if (it == a) png else byteArrayOf(4)
        }
        assertTrue(assets.syncDictionaryIcons(listOf(a, b, "/api/user/checkAuth"), download) { true })
        assertEquals(setOf(a, b), fetched.toSet())
        assets.handbook(url, { png }) { it }
        val reopened = ArtworkCache(storage)
        assertTrue(reopened.syncDictionaryIcons(listOf(a, b), { error("already saved") }) { true })
        assertContentEquals(png, reopened.handbook(a, { error("offline") }) { it })
        assertContentEquals(byteArrayOf(4), reopened.handbook(b, { error("offline") }) { it })
        assertTrue(reopened.syncDictionaryIcons(listOf(b), { error("already saved") }) { true })
        assertFailsWith<IllegalStateException> { reopened.handbook(a, { error("removed") }) { it } }
        assertContentEquals(png, reopened.handbook(url, { error("offline") }) { it })
    }

    @Test fun publicModelCannotBorrowPrivateOrAnotherScreenUrl() = runTest {
        val api = Transport { _,_,_ -> Response(200,"""[{"uuid":"$id","name":"Дом","tileType":"floor",
          "width":1,"height":1,"lodUrl":"$path","renderUrl":"/api/public/sessions/OTHER/map-models/$id/render?sha=0"}]""") }
        val model = Maps(api,Memory()).publicModels("DEMO").single()
        assertNull(model.lodUrl)
        assertNull(model.renderUrl)
    }
}
