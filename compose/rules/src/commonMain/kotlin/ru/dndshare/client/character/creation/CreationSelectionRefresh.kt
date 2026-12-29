package ru.dndshare.client.character.creation

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*

private fun CreationContext.entryName(id: Long) = items[id]?.name ?: "№$id"

internal fun CreationContext.refreshCatalogueChoices(
    affectedFields: Set<String>,
    removed: MutableList<String>,
): CreationContext {
    if (draft.choices.isEmpty()) return this
    var current = this
    val offered = mutableSetOf<String>()
    for (step in 1..3) {
        for (choice in creationChoices(current, step, assessRequirements = false)) {
            offered += choice.key
            if (!choice.itemOptions || choice.waitingForChoice) continue
            val picked = current.picked(choice.key)
            if (picked.isEmpty()) continue
            val allowed = choice.options.mapTo(hashSetOf()) { it.first }
            for (value in picked.distinct()) {
                // Earlier removals can already have cleared dependent selections.
                if (value in allowed || value !in current.picked(choice.key)) continue
                val id = value.toLongOrNull() ?: continue
                removed += choice.title + " · " + entryName(id)
                current = current.copy(draft = pickCreationChoice(current, choice.key, value, choice.count))
            }
        }
    }

    val branches = current.draft.choices.filterKeys { field ->
        val expired = (field.startsWith("selection:") || field in affectedFields) && field !in offered
        if (expired) removed += "Выбор недоступной ветви"
        !expired
    }
    current = current.copy(draft = current.draft.copy(choices = branches))
    val owners = buildSet {
        for (race in listOf(true, false)) current.features(race).forEach { add(it.id.toString()) }
        creationFeatSelections(current, stableIds = true).forEach { add(it.prefix) }
    }
    val choices = branches.filterKeys { field ->
        val prefix = field.substringBefore('|')
        val owner = prefix.removePrefix("origin:").toLongOrNull()
        if ('|' in field && owner != null && prefix !in owners) {
            removed += "Способность · " + entryName(owner)
            false
        } else true
    }
    return current.copy(draft = current.draft.copy(choices = choices))
}

internal fun CreationContext.refreshEquipment(removed: MutableList<String>): CreationDraft {
    fun available(row: JsonObject): Boolean {
        val id = row["item_id"].referenceId() ?: return true
        if (availableItem(id) != null) return true
        removed += "Снаряжение · " + entryName(id)
        return false
    }
    val filtered = draft.copy(
        cart = draft.cart.filter(::available),
        additionalEquipment = draft.additionalEquipment.filter(::available),
    )
    if (draft.equipmentChoices.isEmpty()) return filtered
    val plan = equipmentPlan(this) ?: return filtered
    val groups = draft.equipmentChoices.toMutableMap()
    fun refresh(group: String, definitions: List<EquipmentPick>) {
        val row = groups[group] as? JsonObject ?: return
        val picks = row["picks"] as? JsonObject ?: return
        val next = picks.toMutableMap()
        for (pick in definitions) {
            val values = picks[pick.key] as? JsonArray ?: continue
            // Positions are meaningful for repeated picks. Clear the unavailable slot in place.
            next[pick.key] = JsonArray(values.map { value ->
                if (value == JsonNull || pick.resolve(value) != null) value else {
                    val label = value.referenceId()?.let { entryName(it) } ?: (value as? JsonPrimitive)?.content ?: pick.label
                    removed += pick.label + " · " + label
                    JsonNull
                }
            })
        }
        groups[group] = JsonObject(row + ("picks" to JsonObject(next)))
    }
    refresh("__fixed", plan.fixedPicks)
    for (group in plan.groups) group.selected(draft)?.let { refresh(group.id, it.picks) }
    return filtered.copy(equipmentChoices = JsonObject(groups))
}
