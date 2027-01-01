package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

/** Same structured prerequisite checks as the web; prose prerequisites remain descriptive. */
internal fun featLevelRequirements(item: CatalogueItem, level: Int, category: String?): List<String> = buildList {
    if (category != null && item.data.text("category") != category)
        add("Требуется черта выбранной категории.")
    val minimumLevel = item.featMinimumLevel()
    if (level < minimumLevel) add("$minimumLevel уровень")
}

private fun CatalogueItem.featMinimumLevel(): Int {
    val prereq = data["prereq"].objectValue()
    val categoryLevel =
        when (data.text("category")) {
            "general" -> 4
            "epic_boon" -> 19
            else -> 0
        }
    return maxOf(categoryLevel, prereq["min_level"].number())
}

private fun JsonObject.featMinimums() =
        this["min_stats"]
            .arrayValue()
            .map { it.objectValue() }
            .filter { it["ability"].referenceId() != null && it["value"] != null }

private fun JsonObject.statCondition(rows: List<JsonObject>, suffix: String): String =
    rows.joinToString(if (text("min_stats_mode") == "any") " или " else " и ") {
        val label = ru.dndshare.client.character.creation.statTitles.getOrNull(it["ability"].number() - 1) ?: "Характеристика"
        "$label ${it["value"].number()}$suffix"
    }

fun CatalogueItem.featPrerequisiteLabel(): String {
    val prereq = data["prereq"].objectValue()
    return prereq.text("text").ifBlank {
        buildList {
            val minimums = prereq.featMinimums()
            if (minimums.isNotEmpty()) add(prereq.statCondition(minimums, "+"))
            if (prereq["spellcasting"] == JsonPrimitive(true)) add("Заклинательство")
            if (prereq["armor_prof"].arrayValue().isNotEmpty()) add("Владение доспехами")
            featMinimumLevel().takeIf { it > 0 }?.let { add("$it уровень") }
        }.joinToString(" · ").ifBlank { "Без требований" }
    }
}

fun featRequirements(
    item: CatalogueItem,
    scores: Map<String, Int>,
    level: Int,
    spellcasting: Boolean,
    armorProfIds: Set<Long>,
    category: String? = null,
): List<String> = buildList {
    val prereq = item.data["prereq"].objectValue()
    val stats = listOf("STR", "DEX", "CON", "INT", "WIS", "CHA")
    val minimums = prereq.featMinimums()
    if (minimums.isNotEmpty()) {
        val checks = minimums.map { row ->
            (scores[stats.getOrNull(row["ability"].number() - 1)] ?: 0) >= row["value"].number()
        }
        val any = prereq.text("min_stats_mode") == "any"
        if (!(if (any) checks.any { it } else checks.all { it }))
            add(prereq.statCondition(minimums, ""))
    }
    if (prereq["spellcasting"] == JsonPrimitive(true) && !spellcasting)
        add("Способность накладывать заклинания")
    addAll(featLevelRequirements(item, level, category))
    val requiredArmor = prereq["armor_prof"].arrayValue().mapNotNull { it.referenceId() }
    if (!armorProfIds.containsAll(requiredArmor)) add("Требуемое владение доспехами")
}

/**
 * The shared static grant contract, before labels are resolved against the character's
 * dictionaries.
 */
fun featGrants(item: CatalogueItem, choices: JsonObject): JsonObject {
    val grants =
        item.data["grants"]
            .objectValue()
            .mapValues { JsonArray(it.value.arrayValue()) }
            .toMutableMap()
    for (choice in ru.dndshare.client.character.creation.itemChoices(item)) {
        val key = choice.text("grant_proficiency")
        if (key.isBlank()) continue
        grants[key] =
            JsonArray(
                (grants[key].arrayValue() + choices[choice.text("key")].arrayValue()).distinctBy {
                    it.referenceId()?.toString() ?: it.toString()
                }
            )
    }
    return JsonObject(grants)
}
