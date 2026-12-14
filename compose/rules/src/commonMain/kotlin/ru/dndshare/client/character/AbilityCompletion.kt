package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

/** Between level-ups the owner can complete missing choices, never replace learned abilities. */
fun completeAbilitySet(
    sheet: CharacterSheet, parent: CatalogueItem, additions: Map<Long,JsonObject>,
    items: Map<Long,CatalogueItem>, metadata: HandbookMetadata,
): List<SheetPatch> {
    require(sheet.templateName=="DND5" && parent.data["ability_selection"] is JsonObject &&
        parent.id in featureOwnerIds(sheet) && items[parent.id]==parent) {
        "Набор способностей изменился. Откройте его заново."
    }
    require(featureOwnerIds(sheet).all { it in items }) {
        "Загрузите справочник, чтобы сохранить доступные заклинания."
    }
    val original = selectedAbilityEntries(sheet,parent.id,items)
    require(additions.isNotEmpty() && original.none { it.referenceId() in additions }) {
        "Заменять изученные способности можно только при повышении уровня."
    }
    val newEntries = additions.map { (id,choices) ->
        val item = items[id]
        require(item != null && item.typeId==4L && !item.hidden) { "Эта способность недоступна." }
        buildJsonObject {
            put("id",id)
            if (choices.isNotEmpty()) put("choices",choices)
        }
    }
    val changes = applyAbilitySelection(sheet,parent,original+newEntries,items,metadata)
        .filter { it.path!=sheetPath("values","states") }
    val next = sheet.copy(data=applySheetPatches(sheet.data,changes))
    return changes + abilitySpellGrantPatches(next,items)
}
