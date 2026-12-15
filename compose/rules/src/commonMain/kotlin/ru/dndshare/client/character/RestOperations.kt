package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

fun restPatches(
    derived:DndDerivedValues,
    input:JsonObject,
):List<SheetPatch> {
    val sheet=derived.sheet
    val items=derived.items
    val policy=derived.metrics.rest
    val kind = input.text("kind")
    require(kind in setOf("short", "long", "dawn"))
    var next = sheet
    fun update(key: String, value: JsonElement) {
        next =
            next.copy(
                data =
                    applySheetPatches(
                        next.data,
                        listOf(SheetPatch(path = sheetPath("values", key), value = value)),
                    )
            )
    }
    val hp = sheet.values["hp"].objectValue()
    val maximum = derived.metrics.maximum
    val originals=hp["hitDice"].arrayValue().filterIsInstance<JsonObject>()
    val pools=sheet.hitPools().map { pool ->
        val original=originals.firstOrNull { it.text("die")==pool.die }.orEmpty()
        JsonObject(original+mapOf("die" to JsonPrimitive(pool.die),"total" to JsonPrimitive(pool.total),
            "used" to JsonPrimitive(pool.used)))
    }
    if (kind == "long") {
        var remaining = policy.hitDice
        val restored = pools.map { row ->
            val used = row["used"].number()
            val requested = if (input["recovery"] is JsonObject)
                input["recovery"].objectValue()[row.text("die")].number() else remaining
            val amount = minOf(remaining, used, requested.coerceAtLeast(0))
            remaining -= amount
            JsonObject(row + ("used" to JsonPrimitive(used - amount)))
        }
        update(
            "hp",
            JsonObject(
                hp +
                    mapOf(
                        "current" to JsonPrimitive(maximum),
                        "temp" to JsonPrimitive(0),
                        "ds_success" to JsonPrimitive(0),
                        "ds_failure" to JsonPrimitive(0),
                        "hitDice" to JsonArray(restored),
                    )
            ),
        )
        val exhaustion = sheet.values["exhaustion"].objectValue()
        if (exhaustion["level"].number() > 0)
            update(
                "exhaustion",
                JsonObject(
                    exhaustion + ("level" to JsonPrimitive(policy.nextExhaustion))
                ),
            )
    } else if (kind == "short") {
        val spent = input["hitDiceSpent"].arrayValue().map { it.objectValue() }
        require(spent.all { entry -> pools.any { it.text("die")==entry.text("die") } }) {
            "В листе нет такой кости хитов."
        }
        val updatedPools = pools.map { row ->
            val count = spent.count { it.text("die") == row.text("die") }
            require(count <= row["total"].number() - row["used"].number()) {
                "Недостаточно костей хитов."
            }
            JsonObject(row + ("used" to JsonPrimitive(row["used"].number() + count)))
        }
        if (spent.isNotEmpty())
            update(
                "hp",
                JsonObject(
                    hp +
                        mapOf(
                            "current" to
                                JsonPrimitive(
                                    minOf(
                                        maximum,
                                        hp["current"].number() +
                                            spent.sumOf { it["healing"].number().coerceAtLeast(0) },
                                    )
                                ),
                            "hitDice" to JsonArray(updatedPools),
                        )
                ),
            )
    }
    if (kind != "dawn" && sheet.values["spells"] is JsonObject) {
        val spells = sheet.values["spells"].objectValue()
        val slots = spells["slot_pools"].objectValue()
        val updated = slots.toMutableMap()
        for (pool in
            if (kind == "long") listOf("long_rest", "short_rest")
            else listOf("short_rest")) updated[pool] =
            JsonArray(
                slots[pool].arrayValue().map {
                    JsonObject(it.objectValue() + ("used" to JsonPrimitive(0)))
                }
            )
        update("spells", JsonObject(spells + ("slot_pools" to JsonObject(updated))))
    }
    for (resource in resourceControls(next, items, includeInactive = true,limits=policy.pools)) {
        val row=policy.pools.getValue(resource.key)
        val amount=when (kind) {
            "short" -> row.onShort
            "long" -> row.onLong
            else -> if (row.dawnLimit==0) row.atDawn else {
                val rolled=input["dawnRolls"].objectValue()[resource.key]?.number()
                    ?: error("Бросьте кости восстановления на рассвете.")
                row.atDawn+rolled.coerceIn(0,row.dawnLimit)
            }
        }
        if (amount != resource.value)
            next =
                next.copy(
                    data =
                        applySheetPatches(
                            next.data,
                            listOf(resourceValuePatch(next, resource, amount)),
                        )
                )
    }
    if (kind == "dawn")
        next =
            next.copy(
                data =
                    applySheetPatches(
                        next.data,
                        advanceSelectedWeaponTargets(next, items) +
                            advanceItemUseCooldowns(next, items),
                    )
            )
    return (sheet.values.keys + next.values.keys).mapNotNull { key ->
        next.values[key]
            ?.takeIf { it != sheet.values[key] }
            ?.let { SheetPatch(path = sheetPath("values", key), value = it) }
    }
}
