package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

/**
 * Incomplete choice forms may be projected for eligibility, but never committed without validation.
 */
fun abilitySelectionDraft(
    sheet: CharacterSheet,
    parentId: Long,
    entries: List<JsonElement>,
    items: Map<Long, CatalogueItem>,
): CharacterSheet {
    val previous = selectedAbilityEntries(sheet, parentId, items)
    val unrelated = sheet.values["abilities_class"].arrayValue() - previous.toSet()
    val selected = entries.mapNotNull { raw ->
        val id = raw.referenceId() ?: return@mapNotNull null
        val old = previous.firstOrNull { it.referenceId() == id }.objectValue()
        JsonObject(
            old +
                raw.objectValue() +
                mapOf("id" to JsonPrimitive(id), "selection_source" to JsonPrimitive(parentId))
        )
    }
    return sheet.copy(
        data =
            applySheetPatches(
                sheet.data,
                listOf(
                    SheetPatch(
                        path = sheetPath("values", "abilities_class"),
                        value = JsonArray(unrelated + selected),
                    )
                ),
            )
    )
}

fun advancementPreview(plan: LevelAdvancement): CharacterSheet {
    if (plan.input["advance"] != JsonPrimitive(true)) return plan.sheet
    val values = plan.sheet.values.toMutableMap()
    values["lvl"] =
        JsonObject(values["lvl"].objectValue() + ("level" to JsonPrimitive(plan.total + 1)))
    values["classes"] = JsonArray(plan.classesAfter())
    advancementProficiencies(plan, values, preview = true)
    applyLevelImprovement(plan, values, preview = true)
    val advanced = plan.sheet.copy(data = JsonObject(plan.sheet.data + ("values" to JsonObject(values))))
    val old = values["abilities_class"].arrayValue()
    values["abilities_class"] =
        JsonArray(
            old +
                plan.newFeatures
                    .filter { feature -> old.none { it.referenceId() == feature.id } }
                    .map { feature ->
                        initialResources(feature, buildJsonObject {
                            put("id", feature.id)
                            put("choices", plan.choices(feature))
                        }, advanced)
                    }
        )
    var projected =
        plan.sheet.copy(data = JsonObject(plan.sheet.data + ("values" to JsonObject(values))))
    for (parent in plan.selectionParents) projected =
        abilitySelectionDraft(
            projected,
            parent.id,
            plan.selected(parent).map { feature ->
                val entry = buildJsonObject {
                    put("id", feature.id)
                    put("choices", plan.choices(feature))
                }
                if (old.any { it.referenceId() == feature.id }) entry else initialResources(feature, entry, advanced)
            },
            plan.references,
        )
    if (plan.charClass==null) return projected
    val next=projected.values.toMutableMap()
    val choices=next["feature_choices"].objectValue().toMutableMap()
    val remaining = next["abilities_class"].arrayValue().mapNotNull { it.referenceId() }.toSet()
    val removed = old.mapNotNull { it.referenceId() }.toSet() - remaining
    choices.keys.removeAll { it.substringBefore(':').toLongOrNull() in removed }
    for (feature in plan.newFeatures + plan.selectionParents.flatMap(plan::selected))
        choices.indexFeatureChoices(feature, plan.choices(feature))
    if (choices.isNotEmpty() || "feature_choices" in next) next["feature_choices"]=JsonObject(choices)
    applyAdvancementSpellbook(plan,next,preview=true)
    return projected.copy(data=JsonObject(projected.data+("values" to JsonObject(next))))
}
