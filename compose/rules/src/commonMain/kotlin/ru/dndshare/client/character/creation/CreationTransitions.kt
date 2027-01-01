package ru.dndshare.client.character.creation

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.text

/** Invalidate only choices owned by the changed source; other wizard steps keep their work. */
fun chooseCreationItem(context: CreationContext, key: String, id: Long): CreationDraft {
    val draft = context.draft
    if (draft.selected[key] == id) return draft
    val selected =
        draft.selected.toMutableMap().apply {
            put(key, id)
            if (key == "race") remove("subrace")
            if (key == "charClass") remove("subclass")
        }
    var next = context.copy(draft = draft.copy(selected = selected))
    if (key == "subrace" && next.variantOwner?.id != context.variantOwner?.id)
        next = next.copy(draft = next.draft.copy(raceVariant = ""))
    return resetCreationSource(context, next, key)
}

fun chooseCreationVariant(context: CreationContext, value: String): CreationDraft {
    if (context.draft.raceVariant == value) return context.draft
    return resetCreationSource(
        context,
        context.copy(draft = context.draft.copy(raceVariant = value)),
        "variant",
    )
}

private fun creationSourceFields(key: String) = when (key) {
    "race", "subrace", "variant" -> setOf("raceSkills", "raceLanguages", "asi", "feats")
    "charClass", "subclass" -> setOf("classSkills", "classTools", "spells", "cantrips", "spells1")
    "background" -> setOf("backgroundLanguages", "backgroundGold", "originFeat")
    else -> emptySet()
}

private fun resetCreationSource(
    before: CreationContext,
    after: CreationContext,
    key: String,
): CreationDraft {
    val race = key in setOf("race", "subrace", "variant")
    // A subclass can replace its own features but never owns the parent kit,
    // funds or choices. Apply the same validity checks as a book change.
    if (key == "subclass") {
        return after.refreshCatalogueChoices(creationSourceFields(key), mutableListOf()).draft
    }
    val characterClass = key == "charClass"
    val background = key == "background"
    val owners =
        when {
                race -> before.features(true) + after.features(true) + before.selectedItems("feats")
                characterClass -> before.features(false) + after.features(false)
                else -> emptyList()
            }
            .map { it.id.toString() }
            .toSet()
    val shop = after.draft.buyEquipment && (!characterClass || after.item("charClass") != null)
    val fields = creationSourceFields(key)
    return after.draft.copy(
        choices =
            after.draft.choices.filterKeys { field ->
                field !in fields &&
                    field.substringBefore('|') !in owners &&
                    !(characterClass && field.startsWith("selection:")) &&
                    !(background &&
                        (field.startsWith("background:") || field.startsWith("origin:")))
            },
        raceVariant = if (key == "race") "" else after.draft.raceVariant,
        equipmentChoices =
            if (characterClass) JsonObject(emptyMap()) else after.draft.equipmentChoices,
        additionalEquipment = if (characterClass) emptyList() else after.draft.additionalEquipment,
        buyEquipment = shop,
        cart = if (characterClass) emptyList() else after.draft.cart,
        wealth = when {
            !characterClass -> after.draft.wealth
            shop -> after.startingFunds()
            else -> null
        },
        backgroundAsi = if (background) emptyMap() else after.draft.backgroundAsi,
    )
}

data class DraftRefresh(val draft: CreationDraft, val removed: List<String>)

/** Use after a complete catalogue load or a book filter change, never while loading. */
fun CreationContext.refreshSelections(): DraftRefresh {
    if (draft.template != "DND5" || allItems.isEmpty()) return DraftRefresh(draft, emptyList())
    val removed = mutableListOf<String>()
    var current = this
    val affectedFields = mutableSetOf<String>()
    fun drop(key: String, label: String) {
        val old = current.draft
        val id = old.selected[key] ?: return
        removed += label + " · " + (items[id]?.name ?: "№$id")
        val next = current.copy(draft = old.copy(selected = old.selected - key))
        // A missing child does not invalidate starting wealth, equipment or
        // choices supplied by the surviving parent.
        if (key == "subrace" || key == "subclass") {
            affectedFields += creationSourceFields(key)
            // The new book filter already hides the child in current.item().
            // Inspect its unfiltered definition before accepting a same-named parent value.
            val ownedVariant = key == "subrace" && old.raceVariant.isNotBlank() &&
                (items[id]?.originVariants()?.isNotEmpty() ?: true)
            if (ownedVariant) removed += "Вариант происхождения"
            current = if (ownedVariant) next.copy(draft = next.draft.copy(raceVariant = "")) else next
            return
        }
        // Include owners hidden by the new book filter when clearing their dependent choices.
        val before = current.copy(draft = old.copy(contentSources = buildJsonObject { put("allowLegacy", true) }))
        current = next.copy(draft = resetCreationSource(before, next, key))
    }
    if (current.item("race")?.typeId != 8L) drop("race", "Происхождение")
    if (current.children("subrace").none { it.id == current.draft.selected["subrace"] })
        drop("subrace", "Разновидность")
    if (current.draft.raceVariant.isNotBlank() && current.variant == null) {
        removed += "Вариант происхождения"
        affectedFields += creationSourceFields("variant")
        current = current.copy(draft = current.draft.copy(raceVariant = ""))
    }
    if (current.item("charClass")?.typeId != 9L) drop("charClass", "Класс")
    if (current.item("charClass")?.data?.get("subclass_level").number(3) != 1 ||
        current.children("subclass").none { it.id == current.draft.selected["subclass"] })
        drop("subclass", "Подкласс")
    if (current.item("background")?.typeId != 11L) drop("background", "Предыстория")
    current = current.refreshCatalogueChoices(affectedFields, removed)
    current = current.copy(draft = current.refreshTraining(removed))
    return DraftRefresh(current.refreshEquipment(removed), removed.distinct())
}
