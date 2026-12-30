package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.dndshare.client.character.creation.creationStats

internal fun advancementFeatureEntry(
    item: CatalogueItem,
    plan: LevelAdvancement,
    sheet: CharacterSheet,
): JsonObject = featureEntry(item,plan.choices(item),sheet)

internal fun featureEntry(item: CatalogueItem, choices: JsonObject, sheet: CharacterSheet): JsonObject =
    initialResources(item, featureIdentity(item, choices), sheet)

private fun featureIdentity(item: CatalogueItem, choices: JsonObject): JsonObject {
    validateEntryChoices(item, choices)
    val asi = item.data["asi_choice"].objectValue()
    if (asi.isNotEmpty()) {
        val selected = choices[asi.text("choice_key").ifBlank { "ability" }].arrayValue()
        require(
            selected.size == asi["count"].number(1) &&
                selected.distinct().size == selected.size &&
                selected.all { it.number() in 1..6 }
        ) {
            "Выберите прибавку характеристики."
        }
    }
    return buildJsonObject {
        put("id", item.id)
        if (choices.isNotEmpty()) put("choices", choices)
        if (
            item.data["selection_parent_id"].referenceId() != null ||
                item.data["repeatable"] == JsonPrimitive(true)
        )
            put("uid", kotlin.uuid.Uuid.random().toString())
        item.data["selection_parent_id"].referenceId()?.let {
            put("selection_source", it)
        }
    }
}

internal fun initialResources(item: CatalogueItem, entry: JsonObject, sheet: CharacterSheet): JsonObject {
    val total = resourceMaximum(item.data, item, entry, sheet)
    return JsonObject(
        entry +
            buildMap {
                if (total != null) {
                    put("count", JsonPrimitive(total))
                    put("resource_version", JsonPrimitive(1))
                }
                if (item.data["use_resources"].arrayValue().isNotEmpty())
                    put("resource_version", JsonPrimitive(1))
                if (item.data["manual_size"] == JsonPrimitive(true))
                    put("max_use", JsonPrimitive(total ?: 0))
            }
    )
}

/** The chosen improvement affects the initial capacity of new counters. Existing counters keep their state. */
internal fun applyLevelImprovement(plan: LevelAdvancement, values: MutableMap<String, JsonElement>, preview: Boolean) {
    val input = plan.input
    if (!plan.hasAsi || input.text("asiMode") == "skip") return
    val sheet = plan.sheet
    if (input.text("asiMode") == "feat") {
        val feat = plan.feat ?: if (preview) return else error("Выберите черту.")
        val choices = plan.choices(feat)
        val entry = if (preview) buildJsonObject {
            put("id", feat.id)
            if (feat.data["repeatable"] == JsonPrimitive(true)) put("uid", "preview-feat:" + feat.id)
            put("choices", choices)
        } else {
            val failures = plan.featIssues(feat)
            require(failures.isEmpty()) { failures.joinToString(" · ") }
            validateCharacterChoices(feat, choices, sheet, plan.references, plan.metadata)
            featureIdentity(feat, choices)
        }
        val owner = entry.text("uid").ifBlank { feat.id.toString() }
        applyAdvancementFeat(values, feat, choices, plan.metadata, sheet, "feat:$owner", preview)
        val projected = sheet.copy(data = JsonObject(sheet.data + ("values" to JsonObject(values))))
        val added = initialResources(feat, entry, projected)
        values["abilities_feats"] = JsonArray(values["abilities_feats"].arrayValue() + added)
        return
    }
    val deltas = creationStats.associateWith { input["asi"].objectValue()[it].number() }
    if (!preview) require(deltas.values.sum() == 2 && deltas.values.all { it in 0..2 }) {
        "Распределите два повышения характеристик."
    }
    for ((stat, delta) in deltas) {
        if (delta !in 1..2) continue
        if (sheet.statScore(stat) + delta > 20) {
            if (preview) continue
            throw IllegalArgumentException("Характеристика не может превышать 20.")
        }
        appendAdvancementBonus(values, stat, delta, "Повышение (ур. ${plan.total + 1})")
    }
}
