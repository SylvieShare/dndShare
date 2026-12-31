package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import ru.dndshare.client.model.*
import kotlin.test.*

class HandbookRecoveryTest {
    private val item = CatalogueItem(12, 1, "Клинок")
    private val word = Suggest(41, 5, "Рубящий")
    private val complete = SyncPage(1, listOf(SyncEntry(12, 1, "a", false, item)),
        HandbookMetadata(suggests = mapOf("5" to listOf(word))),
        full = true, hasMore = false, cursor = "first", visibleIds = listOf(12), serverTime = "a")
    private fun ok(page: SyncPage) = Response(200, WireJson.encodeToString(page))
    private suspend fun seed(db: Memory) = Catalogue(Transport { _,_,_ -> ok(complete) }, db).sync(1)

    @Test fun validServerCursorCannotStrandMissingOrUnreadableLocalData() = runTest {
        for (damage in listOf("missing", "block", "head", "empty")) {
            val db = Memory()
            seed(db)
            val block = db.rows.keys.single { it.startsWith("library:1:block:") }
            when (damage) {
                "missing" -> db.rows.remove(block)
                "block" -> db.rows[block] = "{"
                "head" -> db.rows["library:1"] = "{"
                "empty" -> db.rows[block] = "[]"
            }
            val paths = mutableListOf<String>()
            val repo = Catalogue(Transport { path,_,_ ->
                paths += path
                if ("cursor=" in path) ok(complete.copy(full=false, entries=emptyList())) else ok(complete)
            },db)
            assertEquals(item,repo.sync(1).entries[12])
            assertEquals(if(damage=="head") 1 else 2,paths.size)
            assertFalse("cursor=" in paths.last())
            val cold = Catalogue(Transport { _,_,_ -> error("offline") }, db).offline(1)!!
            assertEquals(complete.metadata,cold.metadata)
            assertEquals(item,cold.entries[12])
        }
    }

    @Test fun lostStagedPageAndFailedRebuildKeepTheOldDictionaryAndItemsTogether() = runTest {
        val db=Memory()
        seed(db)
        val head=db.rows.getValue("library:1")
        val fresh=complete.copy(metadata=HandbookMetadata(),cursor="second",
            entries=listOf(SyncEntry(12,2,"b",false,item.copy(name="Новый"))))
        var online=false
        val paths=mutableListOf<String>()
        val api=Transport { path,_,_ ->
            paths+=path
            when {
                "cursor=first" in path -> ok(fresh.copy(full=false,hasMore=true,nextCursor="next",cursor=null))
                "cursor=next" in path && online -> ok(fresh.copy(full=false,entries=emptyList(),metadata=null))
                "cursor=" !in path && online -> Response(503)
                else -> Response(0)
            }
        }
        assertFailsWith<Problem> { Catalogue(api,db).sync(1) }
        db.clear("library:1:page:")
        online=true
        val failure=assertFailsWith<Problem> { Catalogue(api,db).sync(1) }
        assertEquals(503,failure.status)
        assertEquals(listOf("first","next","next","full"),paths.map { it.substringAfter("&cursor=","full") })
        assertEquals(head,db.rows["library:1"])
        val old=Catalogue(api,db).offline(1)!!
        assertEquals(item,old.entries[12])
        assertEquals(word,old.metadata.suggests["5"]?.single())
        assertEquals("Новый",Catalogue(api,db).sync(1).entries[12]?.name)
        assertNull(db.rows["library:1:progress"])
    }

    @Test fun unreadableBlockBypassesTheNormalFiveMinuteWait() = runTest {
        val db=Memory()
        seed(db)
        db.clear("library:1:block:")
        val repo=Catalogue(Transport { _,_,_ -> ok(complete) },db)
        assertFailsWith<Problem> { repo.offline(1) }
        assertTrue(repo.needsRefresh(1))
        repo.refreshIfDue(1)
        assertFalse(repo.needsRefresh(1))
        assertEquals(item,repo.offline(1)?.entries?.get(12))
    }

    @Test fun incompleteFullReplyNeverPublishesOrLoops() = runTest {
        val db=Memory()
        seed(db)
        val before=db.rows.toMap()
        var calls=0
        val api=Transport { _,_,_ ->
            check(++calls<=2)
            ok(complete.copy(entries=emptyList(),metadata=HandbookMetadata(),cursor="broken"))
        }
        val repo=Catalogue(api,db)
        assertFailsWith<Problem> { repo.sync(1) }
        assertEquals(before,db.rows)
        assertEquals(0,repo.revision.value)
    }
}
