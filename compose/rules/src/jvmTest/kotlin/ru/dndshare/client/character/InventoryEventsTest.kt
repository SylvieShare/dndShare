package ru.dndshare.client.character

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

class InventoryEventsTest {
    private val items = mapOf(12L to CatalogueItem(12, 10, "Факел"))
    private val model = Json.parseToJsonElement("""{
        "equipped":[{"uid":"ring","item_id":12,"magic_item_id":45,"override":{"name":"Кольцо"}}],
        "sections":[{"id":"a","name":"Сумка","slots":{"ring":0,"torch":1},
          "items":[{"uid":"torch","item_id":12,"count":3}]},
          {"id":"b","name":"Запас","slots":{},"items":[]}]
    }""").jsonObject
    private val torch = inventoryEntry(model, "torch")!!

    @Test fun countMatchesTransitionAndDoesNotIncludeItemParameters() {
        assertNull(inventoryCountEvent(torch, items, 3))
        for (next in listOf(0, 2, 4, 20)) {
            val event = inventoryCountEvent(torch, items, next)!!
            assertEquals(if (next > 3) "item_added" else "item_removed", event.type)
            assertEquals("3 → $next", inventoryTransition(event.type, event.data))
            assertEquals("Факел", event.data["source"].objectValue().text("name"))
        }
        val single = buildJsonObject { put("remaining", 0) }
        assertEquals("1 → 0", inventoryTransition("item_spent", single))
        assertNull(inventoryTransition("item_removed", single))
        assertNull(inventoryTransition("item_spent", buildJsonObject { put("remaining", JsonNull) }))
    }

    @Test fun sectionIncludesEquippedOnlyInItsOwnSpace() {
        val sections = model["sections"].arrayValue()
        assertNull(inventorySectionEvent(model, sections[1].jsonObject, items))
        val event = inventorySectionEvent(model, sections[0].jsonObject, items)!!
        val removed = event.data["removedEntries"].arrayValue().map { it.jsonObject }
        assertEquals(listOf("3 → 0", "1 → 0"), removed.map { inventoryTransition(event.type, it) })
        assertEquals(listOf("torch", "ring"), removed.map { it["source"].objectValue().text("instanceUid") })
        assertEquals(45L, removed.last()["itemId"].referenceId())
        assertEquals("Кольцо", removed.last()["source"].objectValue().text("name"))
        assertFalse("override" in removed.last())
        val after = removeInventorySpace(model, "a")
        assertNull(inventoryEntry(after, "ring"))
        assertNull(inventoryEntry(after, "torch"))
    }

    @Test fun longCustomNamesDoNotInvalidateTheEditOrLoseTheirSource() {
        val name = "ш".repeat(244) + "🔮" + "я".repeat(45)
        val entry = buildJsonObject { put("uid", "local"); put("name", name) }
        val event = inventoryCountEvent(entry, items, 0)!!
        val packet = listOf(event).eventMetadata("table").single()["events"].arrayValue().single().jsonObject
        assertTrue(packet.text("action").length <= 255)
        assertFalse(packet.text("action").last().isHighSurrogate())
        assertEquals(name, packet["data"].objectValue()["source"].objectValue().text("name"))
    }
}
