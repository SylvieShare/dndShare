package ru.dndshare.client.character.creation

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

/** Rebuild before measuring. Some choices write their rank directly into the
 * stat block, others grant it via derived effects on the feature entry. */
internal fun CreationContext.beforeTraining(field: String): DndDerivedValues {
    val source = if (picked(field).isEmpty()) this else
        copy(draft = draft.copy(choices = draft.choices - field))
    return DndDerivedValues(creationEvaluation(source), items, metadata)
}

internal fun JsonObject.trainingKey(value: String): String {
    if (':' in value) return value
    return when (this["from_suggest_id"].referenceId()) {
        15L -> "skill:$value"
        5L -> "tool:$value"
        else -> value
    }
}

internal fun JsonObject.requiresTraining() = this["requires_proficiency"] == JsonPrimitive(true)

/** Drop only expertise that lost its last prerequisite. Missing dictionary
 * pages must not turn a temporarily unknown rank into a destructive edit. */
internal fun CreationContext.refreshTraining(removed: MutableList<String>): CreationDraft {
    var current = this
    for ((field, values) in draft.choices) {
        if ('|' !in field || values.isEmpty()) continue
        val owner = field.substringBefore('|').removePrefix("origin:").toLongOrNull() ?: continue
        val item = availableItem(owner) ?: continue
        val key = field.substringAfter('|')
        val definition = itemChoices(item).firstOrNull { it.text("key") == key } ?: continue
        if (!definition.requiresTraining()) continue
        val ranks by lazy { current.beforeTraining(field) }
        for (value in values.distinct()) {
            val target = definition.trainingKey(value)
            val type = when (target.substringBefore(':')) {
                "skill" -> "15"
                "tool" -> "5"
                else -> continue
            }
            val id = target.substringAfter(':').toLongOrNull() ?: continue
            val label = metadata.suggests[type]?.find { it.id == id }?.value ?: continue
            if (ranks.choiceRank(target) > 0 || value !in current.picked(field)) continue
            removed += item.name + " · " + label
            current = current.copy(draft = pickCreationChoice(current, field, value, definition["count"].number(1)))
        }
    }
    return current.draft
}

fun CreationContext.reconcileTraining(next: CreationDraft): DraftRefresh {
    if (next.template != "DND5" || (draft.selected == next.selected && draft.choices == next.choices &&
        draft.raceVariant == next.raceVariant && draft.contentSources == next.contentSources))
        return DraftRefresh(next, emptyList())
    val removed = mutableListOf<String>()
    val updated = copy(draft = next).refreshTraining(removed)
    return DraftRefresh(updated, removed)
}
