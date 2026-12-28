package ru.dndshare.data

import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.text

class LiveSessionTest {
    private val first = """{"roster":{"sequence":1,"fromSequence":0,"data":[{"charId":30,"name":"A"}],"patches":[]},"chronicle":{"baseline":[{"id":12,"action":"before"}]},"connectedScreens":3}"""
    private val second = """{"roster":{"sequence":2,"fromSequence":1,"patches":[{"op":"set","path":[{"idField":"charId","id":30},"name"],"value":"B"}]},"chronicle":{"events":[{"id":13}],"updates":[{"id":12,"action":"after"}]},"inventory":true}"""

    @Test fun projectionAppliesOrderedChangesAndHistoryUpdates() {
        val projection = Projection()
        val snapshot = projection.accept(first)
        assertEquals(3, snapshot.screens)
        assertEquals("A", snapshot.participants!!.single().text("name"))
        val next = projection.accept(second)
        assertEquals("B", next.participants!!.single().text("name"))
        assertEquals(listOf("12", "13"), next.events.map { it.text("id") })
        assertEquals("after", next.events.first().text("action"))
        assertEquals(13, projection.cursor)
        assertEquals(1, next.inventory)
        assertFailsWith<IllegalStateException> { projection.accept(second) }
    }

    @Test fun revokedConnectionDropsPrivateStateAndStopsRetrying() = runTest {
        for (code in listOf(401,403,404)) {
            var checks=0
            val stream=EventStream { flowOf(first) }
            val frames=sessionStream(stream,"room") { checks++;throw Problem(code,"closed") }.take(3).toList()
            assertEquals(1,checks)
            assertEquals(2,frames.size)
            assertEquals(LiveSession(revoked=true),frames.last())
        }
    }

    @Test fun networkLossPreservesCursorAndDoesNotRevokeAccess() = runTest {
        val paths=mutableListOf<String>()
        val frames=sessionStream(EventStream { paths+=it; flowOf(first) },"room") {
            throw Problem(0,"offline")
        }.take(3).toList()
        assertTrue(frames[1].reconnecting)
        assertFalse(frames[1].revoked)
        assertEquals(frames.first().events,frames[1].events)
        assertEquals("/api/sessions/room/live?after=12",paths.last())
    }

    @Test fun reconnectFromLastDeliveredCursor() = runTest {
        val urls = mutableListOf<String>()
        val frames = sessionStream(EventStream { path ->
            urls += path
            if (urls.size == 1) flowOf(first, second, second) else flowOf(first)
        }, "test").take(4).toList()
        assertFalse(frames[2].connected)
        assertEquals("/api/sessions/test/live?after=13", urls.last())
        assertTrue(frames[3].connected)
    }

    @Test fun reconnectMergesShortBaselineAndLateRowsButIgnoresUnseenUpdates() {
        val projection=Projection()
        projection.accept(first)
        projection.accept(second)
        val state=projection.disconnect()
        assertTrue(state.reconnecting)
        assertFalse(state.connected)
        assertEquals("B",state.participants!!.single().text("name"))
        assertFailsWith<IllegalStateException> {
            projection.accept("""{"roster":{"sequence":3,"fromSequence":2,"patches":[]}}""")
        }
        val fresh=projection.accept("""{"roster":{"sequence":1,"fromSequence":0,"data":[]},
            "chronicle":{"baseline":[{"id":13,"action":"new"}],
             "events":[{"id":5},{"id":14}],"updates":[{"id":12,"action":"updated"},{"id":90}]}}""")
        assertTrue(fresh.connected)
        assertFalse(fresh.reconnecting)
        assertEquals(listOf("5","12","13","14"),fresh.events.map { it.text("id") })
        assertEquals("updated",fresh.events[1].text("action"))
        assertEquals("new",fresh.events[2].text("action"))
        assertTrue(fresh.participants!!.isEmpty())
        assertEquals(14L,projection.cursor)
        assertEquals(1L,fresh.reload)
        assertEquals(2L,fresh.inventory)
    }

    @Test fun badFrameCannotMoveTheCursorOrInstallHalfARoster() {
        val projection=Projection()
        val accepted=projection.accept(first)
        assertFails { projection.accept("""{"roster":{"sequence":2,"data":[]},"chronicle":{"events":[{"id":123},{"id":"bad"}]}}""") }
        assertEquals(accepted,projection.value)
        assertEquals(12L,projection.cursor)
        assertEquals("B",projection.accept(second).participants!!.single().text("name"))
    }

    @Test fun synchronousOpenFailureReconnectsAndNeverDuplicatesOldRows() = runTest {
        var opens=0
        val frames=sessionStream(EventStream {
            if (++opens==1) error("Offline")
            flowOf(first,second)
        },"game").take(3).toList()
        assertTrue(frames[0].reconnecting)
        assertTrue(frames[1].connected)
        assertEquals(2,frames.last().events.size)
        assertEquals(2,opens)
    }
}
