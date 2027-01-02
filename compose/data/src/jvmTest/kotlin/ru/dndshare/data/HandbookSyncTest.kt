package ru.dndshare.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.yield
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import ru.dndshare.client.model.*
import kotlin.test.*

class HandbookSyncTest {
    @Test fun localReadersDoNotProbeTheNetworkEvenForMissingRecords() = runTest {
        val db=Memory()
        val cover=CatalogueItem(190,15,"Покров")
        val word=Suggest(7,12,"Огонь")
        val measured=ItemType(2,"Вещи",instanceFields=Json.parseToJsonElement(
            """[{"key":"length_ft","type":"int","default":50,"applies_when":{"item_data_key":"measurement","value":"length"}}]"""))
        val metadata=HandbookMetadata(types=listOf(ItemType(15,"Эффекты"),measured),
            suggestTypes=listOf(SuggestType(12,"Урон")),suggests=mapOf("12" to listOf(word)))
        val snapshot=SyncPage(1,listOf(SyncEntry(190,1,"a",false,cover)),metadata,
            full=true,hasMore=false,cursor="start",visibleIds=listOf(190),serverTime="a")
        Catalogue(Transport { _,_,_ -> Response(200,WireJson.encodeToString(snapshot)) },db).sync(1)
        val restored=Catalogue(Transport { path,_,_ -> error("unexpected offline request: $path") },db)
        val edition=GameContext(sourceId=1,sourceVersionId=11)
        assertEquals(1L,restored.downloadedSourceForType(15,listOf(2L,1L,1L)))
        assertNull(restored.downloadedSourceForType(15,listOf(2L)))
        assertEquals(metadata.types,restored.handbookIndex(edition,true).types)
        assertEquals(listOf(word),restored.handbookDictionary(1,12,true))
        val library=restored.offline(1)
        assertEquals(cover,restored.handbookItem(190,1,library,true))
        assertFailsWith<Problem> { restored.handbookItem(191,1,library,true) }
        assertFailsWith<Problem> { restored.handbookDictionary(1,13,true) }
        assertFailsWith<Problem> { restored.handbookIndex(GameContext(sourceId=2,sourceVersionId=12),true) }
    }

    @Test fun wizardObservesOnlyCompleteSnapshotsOfItsOwnSystem() = runTest {
        val db=Memory()
        val item=CatalogueItem(22,201,"Спутник",userId=7)
        val initial=SyncPage(1,listOf(SyncEntry(22,1,"a",false,item)),HandbookMetadata(),
            full=true,hasMore=false,cursor="start",visibleIds=listOf(22),serverTime="a")
        var fail=true
        val repo=Catalogue(Transport { path,_,_ ->
            val page=when {
                "cursor=start" in path -> SyncPage(1,listOf(SyncEntry(22,2,"b",true)),
                    hasMore=true,nextCursor="next",serverTime="b")
                "cursor=next" in path -> {
                    if(fail) return@Transport Response(503)
                    SyncPage(1,listOf(SyncEntry(23,1,"b",false,item.copy(id=23))),hasMore=false,
                        cursor="finish",visibleIds=listOf(23),serverTime="b")
                }
                "cursor=finish" in path -> SyncPage(1,hasMore=false,cursor="finish",
                    visibleIds=listOf(23),serverTime="b")
                else -> initial
            }
            Response(200,WireJson.encodeToString(page))
        },db)
        val early=repo.snapshotChanges(1)
        repo.sync(1)
        assertEquals(1L,early.first())
        val changes=repo.snapshotChanges(1)
        val observed=mutableListOf<Long>()
        val watch=launch(start=CoroutineStart.UNDISPATCHED) { changes.collect { observed.add(it) } }
        repo.sync(3)
        assertFailsWith<Problem> { repo.sync(1) }
        yield()
        assertTrue(observed.isEmpty())
        assertEquals(setOf(22L),repo.offline(1)!!.entries.keys)
        fail=false
        repo.refreshAfterEdit(1)
        yield()
        assertEquals(listOf(2L),observed)
        assertEquals(setOf(23L),repo.offline(1)!!.entries.keys)
        repo.sync(1)
        yield()
        assertEquals(listOf(2L),observed)
        watch.cancel()
    }

    @Test fun automaticallyChecksTheSavedCursorAndUpdatesUnopenedDictionaries() = runTest {
        val db = Memory()
        var time = 10_000L
        val paths = mutableListOf<String>()
        val item = CatalogueItem(12, 2, "Ёж")
        val word = Suggest(3, 5, "Общий", iconImageUrl="/api/storage/images/10")
        val metadata = HandbookMetadata(
            types = listOf(ItemType(2, "Звери")),
            suggestTypes = listOf(SuggestType(5, "Языки", iconImageUrl="/api/storage/images/11", countItems=1)),
            suggests = mapOf("5" to listOf(word)),
            books = listOf(Book(7, "Книга игрока")),
        )
        var response = SyncPage(1, listOf(SyncEntry(12, 1, "x", false, item)), metadata,
            full = true, hasMore = false, cursor = "first", visibleIds = listOf(12), serverTime = "x")
        var connected = true
        val api = Transport { path, _, _ ->
            paths.add(path)
            if (connected) Response(200, WireJson.encodeToString(response)) else Response(0)
        }

        Catalogue(api, db) { time }.refreshIfDue(1)
        val restored = Catalogue(api, db) { time }
        connected = false
        assertEquals(listOf(word), restored.handbookDictionary(1, 5))
        assertEquals(listOf("/api/storage/images/10","/api/storage/images/11"),restored.dictionaryIconUrls(listOf(1)))
        assertEquals(metadata.books, restored.handbookIndex(GameContext(sourceId = 1, sourceVersionId = 11)).books)
        val firstCalls = paths.size
        time += 299_000
        assertEquals(1_000L, restored.refreshIfDue(1))
        assertEquals(firstCalls, paths.size)
        time += 1_000
        assertFailsWith<Problem> { restored.refreshIfDue(1) }
        assertEquals(item, restored.offline(1)?.entries?.get(12))

        connected = true
        response = response.copy(full = false, entries = emptyList())
        val originalBlocks = db.rows.filterKeys { ":block:" in it }
        restored.refreshIfDue(1)
        assertTrue(paths.last().endsWith("&cursor=first"))
        assertEquals(0, restored.revision.value)
        assertEquals(originalBlocks, db.rows.filterKeys { ":block:" in it })

        time += 300_000
        val renamed = word.copy(value = "Торговый")
        response = response.copy(cursor = "second", metadata = metadata.copy(suggests = mapOf("5" to listOf(renamed))))
        restored.refreshIfDue(1)
        assertEquals(1, restored.revision.value)
        assertEquals(listOf(renamed), restored.handbookDictionary(1, 5))
        assertEquals(originalBlocks, db.rows.filterKeys { ":block:" in it })
    }

    @Test fun newShopItemAppearsOnFirstDueCheckAcrossRestarts() = runTest {
        val db=Memory()
        var time=10_000L
        val paths=mutableListOf<String>()
        val item=CatalogueItem(9805,1,"Учебный клинок")
        val metadata=HandbookMetadata(types=listOf(ItemType(1,"Оружие")))
        var response=SyncPage(1, emptyList(),metadata,full=true,hasMore=false,
            cursor="before",visibleIds=emptyList(),serverTime="a")
        val api=Transport { path,_,_ ->
            paths+=path
            Response(200,WireJson.encodeToString(response))
        }
        Catalogue(api,db){time}.refreshIfDue(1)
        val library=Catalogue(api,db){time}
        response=response.copy(full=false,cursor="after",entries=listOf(SyncEntry(9805,2,"b",false,item)),
            visibleIds=listOf(9805),serverTime="b")
        time+=299_999
        assertEquals(1L,library.refreshIfDue(1))
        assertEquals(1,paths.size)
        assertTrue(requireNotNull(library.offline(1)).entries.isEmpty())
        time++
        library.refreshIfDue(1)
        assertEquals(2,paths.size)
        assertTrue(paths.last().endsWith("&cursor=before"))
        assertEquals(item,library.offline(1)?.entries?.get(9805))
        assertEquals(item,Catalogue(api,db){time}.offline(1)?.entries?.get(9805))
    }

    @Test fun redSchemaAndDictionaryRefreshWithoutAnItemRevision() = runTest {
        val db=Memory()
        val item=CatalogueItem(40,26,"Киберимплант")
        val type=ItemType(26,"Киберимпланты")
        val metadata=HandbookMetadata(types=listOf(type))
        var page=SyncPage(1,listOf(SyncEntry(40,7,"x",false,item)),metadata,
            full=true,hasMore=false,cursor="same",visibleIds=listOf(40),serverTime="x")
        val api=Transport { _,_,_ -> Response(200,WireJson.encodeToString(page)) }
        val repo=Catalogue(api,db)
        repo.sync(3)
        val before=repo.revision.value
        val blocks=db.rows.filterKeys { ":block:" in it }
        val fields=WireJson.parseToJsonElement("""[{"key":"facts","fields":[{"key":"surgery","type":"select",
            "options":[{"value":"notApplicable","label":"Не требуется"}]}]}]""")
        val word=Suggest(41,27,"Не требуется",code="notApplicable")
        page=page.copy(full=false,entries=emptyList(),metadata=metadata.copy(
            types=listOf(type.copy(fields=fields)),suggests=mapOf("27" to listOf(word))))
        repo.sync(3)
        assertEquals(before+1,repo.revision.value)
        assertEquals(blocks,db.rows.filterKeys { ":block:" in it })
        val restored=Catalogue(Transport { _,_,_ -> error("Offline") },db).offline(3)!!
        assertEquals(fields,restored.metadata.types.single().fields)
        assertEquals(word,restored.metadata.suggests.getValue("27").single())
        assertEquals(item,restored.entries.getValue(40))
    }

    @Test fun multiBlockReadKeepsOrderAndRejectsAnIncompleteSnapshot()=runTest {
        val db=Memory()
        val items=(1L..247L).map { CatalogueItem(it,2,"Предмет $it") }
        val page=SyncPage(1,items.map { SyncEntry(it.id,1,"x",false,it) },HandbookMetadata(),
            full=true,hasMore=false,cursor="all",visibleIds=items.map { it.id },serverTime="x")
        val api=Transport { _,_,_ -> Response(200,WireJson.encodeToString(page)) }
        Catalogue(api,db).sync(1)
        val offline=Catalogue(Transport { _,_,_->error("Unexpected request") },db)
        val blocks=db.rows.keys.filter { it.startsWith("library:1:block:") }
        assertTrue(blocks.size>3)
        val key=blocks[3]
        val raw=db.rows.remove(key)!!
        assertFailsWith<Problem> { offline.offline(1) }
        db.rows[key]=raw
        val complete=offline.offline(1)!!
        assertEquals(items,complete.entries.values.toList())
        assertSame(complete,offline.offline(1))
    }

    @Test fun fullResetCanRecoverIncompleteLocalBlocks() = runTest {
        val db = Memory()
        val item = CatalogueItem(12, 2, "Ёж")
        val full = SyncPage(1, listOf(SyncEntry(12, 1, "x", false, item)), HandbookMetadata(),
            full = true, hasMore = false, cursor = "first", visibleIds = listOf(12), serverTime = "x")
        val api = Transport { path, _, _ ->
            if ("cursor=" in path) Response(409) else Response(200, WireJson.encodeToString(full))
        }
        Catalogue(api, db).sync(1)
        db.clear("library:1:block:")
        assertEquals(item, Catalogue(api, db).sync(1).entries[12])
    }

    @Test fun readsThePublishedCopyWhileADeltaIsDownloading() = runTest {
        val db = Memory()
        val entered = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        var time = 20_000L
        val initial = SyncPage(1, metadata = HandbookMetadata(), full = true, hasMore = false, cursor = "head",
            visibleIds = emptyList(), serverTime = "x")
        var checks = 0
        val api = Transport { path, _, _ ->
            checks++
            val reply = if ("cursor=head" in path) {
                entered.complete(Unit)
                finish.await()
                initial.copy(full = false)
            } else initial
            Response(200, WireJson.encodeToString(reply))
        }
        val repo = Catalogue(api, db) { time }
        repo.refreshIfDue(1)
        time += 300_000
        val first = async { repo.refreshIfDue(1) }
        entered.await()
        val second = async { repo.refreshIfDue(1) }
        assertNotNull(repo.offline(1))
        finish.complete(Unit)
        first.await()
        second.await()
        assertEquals(2, checks)
    }
}
