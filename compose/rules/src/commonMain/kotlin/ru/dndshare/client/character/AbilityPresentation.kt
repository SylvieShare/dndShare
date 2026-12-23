package ru.dndshare.client.character

import kotlinx.serialization.json.JsonObject
import ru.dndshare.client.model.text

fun abilityScalingLabel(data: JsonObject, level: Int): String {
    fun current(field: String, key: String) = data[field].arrayValue().map { it.objectValue() }
        .filter { it[key] != null && it.text(key).isNotBlank() && it["level"].number(1) <= level }
        .maxByOrNull { it["level"].number(1) }?.text(key).orEmpty()

    val label = current("display_scaling", "label")
    if (label.isNotBlank()) return label
    val dice = data["weapon_damage"].arrayValue().mapNotNull { raw ->
        val rule = raw.objectValue()
        if (rule["level"].number(1).coerceAtLeast(1) > level) return@mapNotNull null
        val count = weaponDamageDiceCount(rule, level)
        val die = rule.text("dice")
        if (count > 0 && die.isNotBlank()) count.toString() + die.replaceFirst(Regex("^[dD]"), "к") else null
    }
    return dice.joinToString(" + ").ifBlank { current("scaling", "value") }
}

fun abilityPassives(feature: OwnedFeature, sheet: CharacterSheet): List<JsonObject> =
    feature.activeRules(sheet, "passive_effects").map { it.rule }
        .filter { it.text("title").isNotBlank() }.toList()
