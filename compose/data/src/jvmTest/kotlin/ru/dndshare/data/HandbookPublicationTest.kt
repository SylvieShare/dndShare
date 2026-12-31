package ru.dndshare.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import ru.dndshare.client.model.*
import kotlin.test.*

class HandbookPublicationTest {
    private val head = "library:1"
    private val stage = "$head:progress"
    private val db = Memory()
    private fun page(label: String, size: Int = 125): SyncPage {
        val ids = (1L..size.toLong()).toList()
        return SyncPage(1, ids.map { SyncEntry(it,1,"a",false,CatalogueItem(it,1,"$label $it")) },
            HandbookMetadata(), full=true, hasMore=false, cursor=label, visibleIds=ids, serverTime="a")
    }
    private fun repository(store: LocalStore = db, fetch: suspend () -> SyncPage) =
        Catalogue(Transport { _,_,_ -> Response(200,WireJson.encodeToString(fetch())) },store)

    @Test fun outOfSpaceOnSecondBlockDoesNotConsumeMoreSpaceOnEveryRetry() = runTest {
        repository { page("old",1) }.sync(1)
        val before=db.rows.toMap()
        val limited=object: LocalStore by db {
            override suspend fun replace(key:String,expected:String?,value:String?):Boolean {
                if (value!=null && ":block:" in key && db.rows.size>before.size) throw Problem(0,"Нет места")
                return db.replace(key,expected,value)
            }
        }
        repeat(2) {
            assertFailsWith<Problem> { repository(limited) { page("new") }.sync(1) }
            assertEquals(before.keys,db.rows.keys)
            assertEquals(before[head],db.rows[head])
        }
        assertEquals(125,repository { page("new") }.sync(1).entries.size)
    }

    @Test fun competingPublicationRetiresOnlyItsOwnBlocks() = runTest {
        repository { page("old") }.sync(1)
        val winner=repository { page("winner") }
        val slow=repository {
            winner.sync(1)
            page("late")
        }
        assertEquals(409,assertFailsWith<Problem> { slow.sync(1) }.status)
        assertEquals(3,db.rows.keys.count { ":block:" in it })
        assertEquals("winner 1",repository { error("offline") }.offline(1)?.entries?.get(1)?.name)
    }

    @Test fun lateFirstPageCannotOverwriteTheCheckpointOfANewerSnapshot() = runTest {
        repository { page("old",1) }.sync(1)
        var calls=0
        val slow=repository {
            calls++
            if(calls>1)throw Problem(0,"offline")
            repository { page("winner",1) }.sync(1)
            page("late",1).copy(hasMore=true,nextCursor="next",cursor=null)
        }
        assertEquals(409,assertFailsWith<Problem> { slow.sync(1) }.status)
        assertNull(db.rows[stage])
        assertFalse(db.rows.keys.any { ":page:" in it })
    }

    @Test fun checkpointCreatedDuringDownloadStaysResumable() = runTest {
        repository { page("old",1) }.sync(1)
        var sent=false
        val paused=repository {
            if(sent)throw Problem(0,"offline")
            sent=true
            page("partial",1).copy(hasMore=true,nextCursor="next",cursor=null)
        }
        val second=repository {
            assertFailsWith<Problem> { paused.sync(1) }
            page("late",1)
        }
        assertEquals(409,assertFailsWith<Problem> { second.sync(1) }.status)
        assertNotNull(db.rows[stage])
        val completed=repository { page("complete",1).copy(entries=emptyList(),metadata=null) }.sync(1)
        assertEquals("partial 1",completed.entries[1]?.name)
        assertNull(db.rows[stage])
        assertEquals(2,db.rows.size)
    }

    @Test fun offlineReaderFollowsReplacementIfOldBlocksWereRetired() = runTest {
        repository { page("old",1) }.sync(1)
        var switched=false
        val reader=object: LocalStore by db {
            override suspend fun read(key:String):String? {
                if(!switched && ":block:" in key){
                    switched=true
                    repository { page("published",1) }.sync(1)
                }
                return db.read(key)
            }
        }
        val library=repository(reader) { error("offline") }.offline(1)
        assertEquals("published 1",library?.entries?.get(1)?.name)
    }

    @Test fun cancellationAfterCommittedHeadNeverRemovesPublishedData() = runTest {
        val interrupted=object: LocalStore by db {
            override suspend fun replacePair(first:LocalChange,second:LocalChange,checks:Map<String,String?>):Boolean {
                val ok=db.replacePair(first,second,checks)
                if(first.key==head && ok)throw CancellationException("late result")
                return ok
            }
        }
        assertFailsWith<CancellationException> { repository(interrupted) { page("new") }.sync(1) }
        assertEquals(125,repository { error("offline") }.offline(1)?.entries?.size)
    }
}
