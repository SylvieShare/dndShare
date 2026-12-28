package ru.dndshare.data

import kotlin.test.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

class ChatWindowTest {
    private fun page(ids:IntProgression,more:Boolean,edit:Int?=null)=buildJsonObject {
        put("hasMore",more)
        putJsonArray("events") {
            for (id in ids) addJsonObject {
                put("id",id)
                put("type","chat_message")
                putJsonObject("data") {
                    put("senderCharUuid",if (id%2==0) "hero" else "other")
                    put("recipientCharUuid",if (id%2==0) "other" else "hero")
                    put("message",if (id==edit) "changed" else "original")
                }
            }
        }
    }

    private fun ChatWindow.ids()=rows.map { it.text("id").toInt() }

    @Test fun oneNewMessageDoesNotLoseTheBoundaryOfThePreviousPage()=runTest {
        val first=ChatWindow("hero","other").refresh { page(100 downTo 51,true) }
        val both=first.earlier { cursor -> assertEquals(51L,cursor);page(50 downTo 1,false) }
        val refreshed=both.refresh { cursor -> assertNull(cursor);page(101 downTo 52,true) }
        assertEquals((101 downTo 1).toList(),refreshed.ids())
        assertFalse(refreshed.hasMore)
        assertSame(refreshed,refreshed.earlier { error("No more pages") })
    }

    @Test fun reconnectReadsThroughTheOldHeadEvenWithSparseIdsAndUpdatesOldChanges()=runTest {
        val first=ChatWindow("hero","other").refresh { page(100 downTo 2 step 2,false) }
        val calls=mutableListOf<Long?>()
        val window=first.refresh(setOf(12L)) { cursor ->
            calls+=cursor
            val top=cursor?.toInt()?.minus(2) ?: 344
            page(top downTo maxOf(2,top-98) step 2,top>100,12)
        }
        assertEquals(listOf(null,246L,146L,46L),calls)
        assertEquals((344 downTo 2 step 2).toList(),window.ids())
        assertEquals("changed",window.rows.first { it.text("id")=="12" }.getValue("data").jsonObject.text("message"))
    }

    @Test fun disconnectOrStuckCursorCannotPartiallyReplaceHistory()=runTest {
        val first=ChatWindow("hero","other").refresh { page(100 downTo 51,true) }
        assertFailsWith<Problem> {
            first.refresh { if (it==null) page(200 downTo 151,true) else throw Problem(503,"Unavailable") }
        }
        assertFailsWith<Problem> { first.earlier { page(100 downTo 51,true) } }
        assertFailsWith<Problem> { first.refresh { page(1..0,true) } }
        assertEquals((100 downTo 51).toList(),first.ids())
        assertTrue(first.refresh { page(1..0,false) }.rows.isEmpty())
    }
}
