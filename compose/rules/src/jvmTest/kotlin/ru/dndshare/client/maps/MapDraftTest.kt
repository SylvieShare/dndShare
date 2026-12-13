package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import kotlin.test.*

class MapDraftTest {
    val hall = TileModel("a", "Hall", "floor", 2, 1)
    val models = mapOf(hall.id to hall)
    private fun draft(owned: Boolean = true) = MapDraft(buildJsonObject {
        put("document", newMapDocument(6, 4))
        put("revision", 14)
        put("owned", owned)
    })

    @Test fun preservesOtherTilesAndRejectsOverlap() {
        val base = draft()
        val placed = base.place(hall, models, 5, 2, 90)
        val tile = placed.document.tileViews(models).single()
        assertEquals(1, tile.width)
        assertEquals(2, tile.height)
        assertEquals(14, placed.packet.baseVersion)
        assertEquals(placed.packet.mutationId, placed.packet.mutationId)
        assertFailsWith<IllegalArgumentException> { placed.place(hall, models, 4, 3, 0) }
        assertFailsWith<IllegalArgumentException> { base.place(hall, models, 5, 1, 0) }
        assertEquals(base.document, placed.undo().document)
    }

    @Test fun cannotEditForeignMapOrInvalidDimensions() {
        assertFailsWith<IllegalArgumentException> { draft(false).place(hall, models, 2, 1, 0) }
        assertFailsWith<IllegalArgumentException> { newMapDocument(1, 6) }
        assertFailsWith<IllegalArgumentException> { newMapDocument(160, 160) }
    }
}
