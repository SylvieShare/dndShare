package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

/** Join the actual post-rest snapshot by instance key. Titles need not be unique. */
internal fun dawnSummary(derived: DndDerivedValues, after: CharacterSheet, rolls: List<RestRoll>): JsonObject {
    val before = derived.sheet
    val items = derived.items
    fun resources(sheet: CharacterSheet) =
        resourceControls(sheet, items, includeInactive = true, limits = derived.metrics.rest.pools)
    val updated = resources(after).associateBy { it.key }
    val rolled = rolls.associateBy { it.key }
    val targets = selectedWeaponTargets(after, items).associateBy { it.uid }
    val cooldowns = itemUseDawnCandidates(after, items).associateBy { it.uid to it.key }
    return buildJsonObject {
        putJsonArray("recovery") {
            for (row in resources(before)) {
                val next = updated[row.key] ?: continue
                val roll = rolled[row.key]
                if (row.value == next.value && roll == null) continue
                add(buildJsonObject {
                    put("key", row.key)
                    put("title", row.title)
                    put("before", row.value)
                    put("after", next.value)
                    put("total", next.total)
                    put("formula", roll?.formula)
                    put("rolled", roll?.rolled ?: (next.value - row.value))
                    if (roll != null) put("dice", JsonArray(roll.dice.map { JsonPrimitive(it) }))
                })
            }
        }
        putJsonArray("selectedTargets") {
            for (row in selectedWeaponTargets(before, items)) {
                val next = targets[row.uid]?.state ?: continue
                if (next == row.state) continue
                add(buildJsonObject {
                    put("uid", row.uid)
                    put("title", row.item.name + ": " + row.state.text("name"))
                    put("before", row.state["dawns_left"].number())
                    put("after", next["dawns_left"].number())
                    put("status", next.text("status"))
                })
            }
        }
        putJsonArray("cooldowns") {
            for (row in itemUseDawnCandidates(before, items)) {
                val left = cooldowns[row.uid to row.key]?.before ?: 0
                if (left == row.before) continue
                add(buildJsonObject {
                    put("uid", row.uid)
                    put("key", row.key)
                    put("title", row.title)
                    put("before", row.before)
                    put("after", left)
                })
            }
        }
    }
}
