package ru.dndshare.client.character

import kotlin.math.floor
import kotlinx.serialization.json.*
import ru.dndshare.client.model.CatalogueItem
import ru.dndshare.client.model.text

private fun Double?.orZero(): Double = this ?: 0.0

internal fun resourceMaximum(
    rule: JsonObject,
    owner: CatalogueItem,
    entry: JsonObject,
    sheet: CharacterSheet,
): Int? {
    val level = ownerLevel(owner.data, sheet)
    if (rule !== owner.data && level < rule["level"].number(1)) return null
    if (rule["initial_charges"] is JsonObject) {
        val stored =
            if (rule !== owner.data && rule.text("key").isNotBlank())
                entry["resource_maxima"].objectValue()[rule.text("key")]
            else entry["max_use"]
        return (stored as? JsonPrimitive)?.intOrNull?.takeIf { it >= 0 }
    }
    val stat = rule["max_use_stat"].number()
    if (stat in 1..6) {
        val modifier =
            abilityModifier(
                sheet.statScore(listOf("STR", "DEX", "CON", "INT", "WIS", "CHA")[stat - 1])
            )
        val multiplier =
            (rule["max_use_stat_multiplier"] as? JsonPrimitive)?.doubleOrNull?.takeUnless {
                it == 0.0
            } ?: 1.0
        return maxOf(
            rule["max_use_min"].number(1),
            floor(
                    modifier * multiplier +
                        (rule["max_use_bonus"] as? JsonPrimitive)?.doubleOrNull.orZero()
                )
                .toInt(),
        )
    }
    val multiplier = (rule["max_use_level_multiplier"] as? JsonPrimitive)?.doubleOrNull
    if (multiplier != null)
        return maxOf(
            rule["max_use_min"].number(),
            floor(level * multiplier + (rule["max_use_bonus"] as? JsonPrimitive)?.doubleOrNull.orZero()).toInt(),
        )
    if (rule["max_use_scaling"] == JsonPrimitive(true)) {
        owner.data["scaling"]
            .arrayValue()
            .map { it.objectValue() }
            .filter { it["uses"] != null && it["level"].number() <= level }
            .maxByOrNull { it["level"].number() }
            ?.get("uses")
            ?.let {
                return it.number()
            }
    }
    if (rule["manual_size"] == JsonPrimitive(true))
        return (entry["max_use"] ?: rule["max_use"])?.number()
    return rule["max_use"]?.number()
}

fun sheetDefenses(sheet: CharacterSheet, items: Map<Long, CatalogueItem>): List<JsonObject> =
    buildList {
        addAll(sheet.values["defenses"].arrayValue().mapNotNull(::manualDefenseRow))
        addAll(ownedFeatureRules(sheet, items, "defenses").map { it.rule }.filter { it["damage_type"].referenceId() != null })
        val owners = ownedFeatures(sheet, items).filter { it.active(sheet) }
        for (owner in owners) {
            for (raw in owner.item.data["choice_defenses"].arrayValue()) {
                val rule = raw.objectValue()
                val sourceId = rule["source_item_id"].referenceId()
                val source = if (sourceId == owner.item.id) owner else owners.firstOrNull { it.item.id == sourceId }
                val selected = source?.entry?.get("choices").objectValue()[rule.text("choice_key")].arrayValue()
                for (choice in selected) {
                    addAll(rule["options"].arrayValue().map { it.objectValue() }.filter {
                        it.text("value") == choice.jsonPrimitive.content && it["damage_type"].referenceId() != null
                    })
                }
            }
        }
        sheet.values["states"].arrayValue().forEach { raw ->
            val state = raw.objectValue()
            if (state["external_only"] != JsonPrimitive(true))
                addAll(
                    items[state["effect_id"].referenceId()]
                        ?.data
                        ?.get("defenses")
                        .arrayValue()
                        .map { it.objectValue() }
                )
        }
    }
