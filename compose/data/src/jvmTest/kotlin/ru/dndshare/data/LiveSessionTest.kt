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
}
