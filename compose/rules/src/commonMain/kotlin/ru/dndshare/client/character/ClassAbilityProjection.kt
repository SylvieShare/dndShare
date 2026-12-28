package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

/** Only class-owned rows can change here. Other sections may use the same catalogue ID. */
internal fun updateClassAbilities(
    values: MutableMap<String, JsonElement>,
    next: List<JsonElement>,
    items: Map<Long, CatalogueItem>,
) {
    val old = values["abilities_class"].arrayValue().map { it.objectValue() }
    val previous = old.associateBy { it.referenceId() }
    val retained = next.mapNotNull { it.referenceId() }.toSet()
    val removed = old.filter { it.referenceId() !in retained }
    val changed = next.map { it.objectValue() }.filter { entry ->
        val before = previous[entry.referenceId()]
        before == null || before["choices"] != entry["choices"]
    }
    values["abilities_class"] = JsonArray(next)
    if (removed.isNotEmpty() && values["states"] is JsonArray) {
        values["states"] = JsonArray(values["states"].arrayValue().filterNot { raw ->
            val source = raw.objectValue()["source"].objectValue()
            val owner = source["item_id"].referenceId()
            val bucket = source.text("value_id")
            val instance = source.text("entry_key")
            owner != null && (bucket.isEmpty() || bucket == "abilities_class") &&
                source.text("kind") in setOf("ability", "feature_action") &&
                removed.any { row ->
                    row.referenceId() == owner &&
                        (instance.isBlank() || instance == row.text("uid").ifBlank { row.text("id") })
                }
        })
    }
    val index = values["feature_choices"].objectValue().toMutableMap()
    val replaced = (removed + changed).mapNotNull { it.referenceId() }.toSet()
    index.keys.removeAll { it.substringBefore(':').toLongOrNull() in replaced }
    for (row in changed) {
        val feature = items[row.referenceId()] ?: continue
        index.indexFeatureChoices(feature, row["choices"].objectValue())
    }
    if (index.isNotEmpty() || "feature_choices" in values) values["feature_choices"] = JsonObject(index)
}

internal fun projectAdvancementAbilities(
    plan: LevelAdvancement,
    values: MutableMap<String, JsonElement>,
    preview: Boolean,
): List<CatalogueItem> {
    val selections = plan.input["selections"].objectValue()
    val answers = plan.input["choices"].objectValue()
    val advanced = plan.sheet.copy(data = JsonObject(plan.sheet.data + ("values" to JsonObject(values))))
    val features = plan.newFeatures.toMutableList()
    if (!preview) require(selections.keys.all { key -> plan.selectionParents.any { it.id.toString() == key } }) {
        "Набор способностей больше недоступен."
    }
    for (parent in plan.selectionParents) {
        val selected = plan.selected(parent)
        val old = selectedAbilityEntries(plan.sheet, parent.id, plan.references)
        if (!preview) {
            val count = abilitySelectionCount(parent, advanced)
            val requested = selections[parent.id.toString()] ?: JsonArray(old)
            require(requested is JsonArray && selected.size == requested.size) { "Вариант способности недоступен." }
            require(selected.size == count) { "${parent.name}: выберите $count." }
            require(selected.distinctBy { it.id }.size == selected.size) {
                "Одинаковые способности нельзя выбрать дважды."
            }
            require(old.count { row -> selected.none { it.id == row.referenceId() } } <= abilityReplacementCount(parent, advanced)) {
                "${parent.name}: превышено число замен."
            }
            require(selected.all { child ->
                child.typeId == 4L && child.data["selection_parent_id"].referenceId() == parent.id &&
                    (old.any { it.referenceId() == child.id } || (!child.hidden &&
                        contentSourceEligible(child, plan.sheet.data["settings"].objectValue()["contentSources"].objectValue())))
            }) { "Недоступный выбор способности." }
        }
        features.addAll(selected)
    }
    val byId = features.associateBy { it.id }
    if (!preview && (selections.isNotEmpty() || answers.keys.any { it.toLongOrNull() in byId })) {
        require(featureOwnerIds(plan.sheet).all { it in plan.references }) {
            "Для изменения набора загрузите все связанные записи листа."
        }
    }
    val next = mutableListOf<JsonElement>()
    for (raw in values["abilities_class"].arrayValue()) {
        val row = raw.objectValue()
        val id = row.referenceId()
        val parent = row["selection_source"].referenceId() ?: plan.references[id]?.data?.get("selection_parent_id").referenceId()
        if (parent != null && parent.toString() in selections && id !in byId) continue
        val feature = byId[id]
        next += if (feature != null && id.toString() in answers)
            JsonObject(row + ("choices" to plan.choices(feature))) else raw
    }
    val retained = next.mapNotNull { it.referenceId() }.toSet()
    for (feature in byId.values) {
        if (feature.id in retained) continue
        val entry = if (preview) initialResources(feature, buildJsonObject {
            put("id", feature.id)
            put("choices", plan.choices(feature))
            feature.data["selection_parent_id"].referenceId()?.let { put("selection_source", it) }
        }, advanced) else advancementFeatureEntry(feature, plan, advanced)
        next.add(entry)
    }
    updateClassAbilities(values, next, plan.references)
    return byId.values.toList()
}

data class AbilitySelectionMenu(
    val selected: List<Long>,
    val options: List<CatalogueItem>,
    val unavailable: Map<String, String>,
    val count: Int,
    val remainingReplacements: Int,
)

/** Excluded books may still own an existing selection. Let the player undo a draft swap. */
fun LevelAdvancement.selectionMenu(parent: CatalogueItem, evaluation: CharacterSheet): AbilitySelectionMenu {
    val count = abilitySelectionCount(parent, evaluation)
    val existing = selectedAbilityEntries(sheet, parent.id, references).mapNotNull { it.referenceId() }.toSet()
    val chosen = selected(parent).map { it.id }
    val remaining = abilityReplacementCount(parent, evaluation) - existing.count { it !in chosen }
    val options = (existing.mapNotNull(references::get) + items.values.filter {
        it.typeId == 4L && !it.hidden && it.data["selection_parent_id"].referenceId() == parent.id
    }).distinctBy { it.id }
    val blocked = buildMap {
        for (item in options) {
            val id = item.id
            val reason = when {
                id in chosen && id in existing && remaining <= 0 -> "На этом уровне замены недоступны"
                id in chosen -> null
                count == 1 && chosen.singleOrNull() in existing && remaining <= 0 -> "Нет доступных замен"
                count > 1 && chosen.size >= count -> "Сначала снимите один из выбранных вариантов"
                id in existing -> null
                else -> selectedAbilityEligibility(item, parent, evaluation).firstOrNull()
            }
            if (reason != null) put(id.toString(), reason)
        }
    }
    return AbilitySelectionMenu(chosen, options, blocked, count, remaining.coerceAtLeast(0))
}
