package ru.dndshare.client.character

import kotlinx.serialization.json.JsonObject
import ru.dndshare.client.model.text

/** An open cast owns its choice. A refresh may invalidate it, never switch
 * to a different rest pool or a higher circle on the player's behalf. */
data class SpellSlotSelection(val level: Int, val pool: String) {
    fun available(slots: List<JsonObject>): JsonObject? =
        slots.singleOrNull { it["level"].number() == level && it.text("pool") == pool }

    companion object {
        fun initial(level: Int, slots: List<JsonObject>): SpellSlotSelection {
            val first = slots.firstOrNull { it["level"].number() == level }
            return SpellSlotSelection(level, first?.text("pool").orEmpty())
        }
    }
}

fun castCircles(base: Int, slots: List<JsonObject>, spend: Boolean, manual: Boolean): List<Int> =
    if (manual && !spend && base in 1..9) (base..9).toList()
    else slots.map { it["level"].number() }.distinct().sorted()
