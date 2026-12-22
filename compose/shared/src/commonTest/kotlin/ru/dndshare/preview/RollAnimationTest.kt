package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*

class RollAnimationTest {
    @Test fun onlyVisualFacesChangeUntilTheReceiptSettles() {
        val parts = d20Parts(listOf(4, 17), 17, -2)
        val steps = listOf(0,40,85,145,220,310,420,560)
        val frames = steps.map { rollFrame(parts, "15", it, false) }
        for (frame in frames.dropLast(1)) {
            assertFalse(frame.settled)
            assertFalse("dropped" in frame.parts.first())
            val faces = frame.parts.first()["rolls"].arrayValue().map { it.number() }
            assertTrue(faces.all { it in 1..20 })
        }
        assertEquals(frames.first().parts.first()["rolls"].arrayValue()[1].number() - 2,
            frames.first().total.toInt())
        assertEquals("15", frames[5].total)
        assertTrue(frames.last().settled)
        assertEquals(parts, frames.last().parts)
        assertEquals(JsonPrimitive(0), parts.first()["dropped"].arrayValue().single())
        assertEquals("…", rollFrame(parts, "15", 2000, true).total)
    }

    @Test fun outcomesUseKeptNaturalAndRespectMinimumAdjustments() {
        fun result(face: Int) = SheetRollResult("Атака", "advantage", listOf(1, face), face, 6, total = face + 6)
        assertEquals("Крит", sheetOutcome(result(19), 19))
        assertNull(sheetOutcome(result(19), 20))
        assertEquals("Провал", sheetOutcome(result(1), 20))
        assertNull(sheetOutcome(result(1).copy(adjustments = listOf(buildJsonObject {})), 20))
    }
}
