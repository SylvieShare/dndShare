package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*

enum class FeatureSection(val field:String,val type:Long,val title:String) {
    Race("abilities_race",3,"Происхождение"),
    Class("abilities_class",4,"Класс"),
    Feat("abilities_feats",7,"Черты"),
    Story("abilities_story",18,"Сюжет"),
}

private val watched=creationStats.toSet()+setOf("proficiencies","classes","lvl","spells","states","items","weapon")+
    FeatureSection.entries.map { it.field }

private fun CharacterSheet.withChanges(patches:List<SheetPatch>) =
    if (patches.isEmpty()) this else copy(data=applySheetPatches(data,patches))

private fun SheetPatch.bucket():String? {
    if (path.size<2 || path.first()!=JsonPrimitive("values")) return null
    return (path[1] as? JsonPrimitive)?.contentOrNull
}

/** Preserve narrow edits outside a recalculated block. Within that block
 * emit its final value once so history and conflict resolution stay atomic. */
private fun combine(before:CharacterSheet,edits:List<SheetPatch>,extra:List<SheetPatch>):List<SheetPatch> {
    if (extra.isEmpty()) return edits
    val final=before.withChanges(edits+extra)
    val updated=extra.map { requireNotNull(it.bucket()) }.toSet()
    return edits.filterNot { it.bucket() in updated }+updated.mapNotNull { key ->
        val value=final.values[key]
        if (value==before.values[key]) null
        else SheetPatch(path=sheetPath("values",key),value=requireNotNull(value))
    }
}

/** Re-evaluate only after an edit or explicit owner action, never merely by opening a sheet. */
fun reconcileFeatures(
    sheet:CharacterSheet,edits:List<SheetPatch>,items:Map<Long,CatalogueItem>,metadata:HandbookMetadata,
    syncGrants:Boolean=false,
):List<SheetPatch> {
    if (sheet.templateName!="DND5" || !syncGrants && edits.none { it.bucket() in watched }) return edits
    val gearEdited=edits.any { it.bucket()=="items" || it.bucket()=="weapon" }
    if (!syncGrants && !gearEdited && sheet.values["abilities_feats"].arrayValue().isEmpty() &&
        edits.none { it.bucket()=="abilities_feats" }) return edits
    var next=sheet.withChanges(edits)
    val gear=if (gearEdited) changedGearGrants(sheet,next,items) else emptyList()
    if (featureOwnerIds(next).any { it !in items }) {
        val safe=if (syncGrants && !gearEdited) abilitySpellGrantPatches(next,items) else gear
        return combine(sheet,edits,safe)
    }
    val updates=mutableListOf<SheetPatch>()
    fun merge(patches:List<SheetPatch>) {
        if (patches.isNotEmpty()) {
            updates.addAll(patches)
            next=next.withChanges(patches)
        }
    }
    val requirements=featRequirementPatches(next,items,metadata)
    if (requirements.isEmpty() && !syncGrants && gear.isEmpty()) return edits
    merge(requirements)
    val hadBook=next.values["spells"] is JsonObject
    merge(if (requirements.isEmpty() && !syncGrants) gear else abilitySpellGrantPatches(next,items))
    if (!hadBook && next.values["spells"] is JsonObject) {
        // The first externally granted spell may unlock a spellcasting prerequisite.
        merge(featRequirementPatches(next,items,metadata))
        merge(abilitySpellGrantPatches(next,items))
    }
    return combine(sheet,edits,updates)
}

private fun CharacterSheet.requireOwners(items:Map<Long,CatalogueItem>) {
    require(templateName=="DND5")
    require(featureOwnerIds(this).all { it in items }) {
        "Обновите справочник, чтобы проверить источники заклинаний и способностей."
    }
}

fun addOwnedFeature(
    sheet:CharacterSheet,section:FeatureSection,item:CatalogueItem,choices:JsonObject,
    items:Map<Long,CatalogueItem>,metadata:HandbookMetadata,
):List<SheetPatch> {
    sheet.requireOwners(items)
    require(item.id>0 && item.typeId==section.type && !item.hidden && items[item.id]==item &&
        contentSourceEligible(item,sheet.data["settings"].objectValue()["contentSources"].objectValue())) {
        "Запись недоступна для этих книг."
    }
    require(item.data["selection_parent_id"].referenceId()==null) { "Откройте набор классовых способностей." }
    val rows=sheet.values[section.field].arrayValue()
    require(item.data["repeatable"]==JsonPrimitive(true) || rows.none { it.referenceId()==item.id }) {
        "Эта запись уже есть у персонажа."
    }
    validateCharacterChoices(item,choices,sheet,items,metadata)
    val basic=featureEntry(item,choices,sheet)
    val entry=buildJsonObject {
        basic.forEach { (key,value)-> put(key,value) }
        if ("count" !in basic) put("count",0)
        if (section==FeatureSection.Feat) {
            require(item.data["prereq"].objectValue()["armor_prof"].arrayValue().isEmpty() ||
                !metadata.suggests["3"].isNullOrEmpty()) { "Дождитесь загрузки словаря доспехов." }
            if (sheetFeatRequirements(sheet,item,items,metadata).isNotEmpty()) put("requirements_met",false)
        }
    }
    val changes=mutableListOf(SheetPatch(path=sheetPath("values",section.field),value=JsonArray(rows+entry)))
    if (section==FeatureSection.Feat) changes+=featStatBonusPatches(sheet,entry,entry,item)
    return reconcileFeatures(sheet,changes,items,metadata,true)
}

/** The UID identifies one instance of a repeatable feat. A child selection
 * belongs to its parent, and may not be dropped to bypass the replacement limit. */
fun removeOwnedFeature(
    sheet:CharacterSheet,section:FeatureSection,entry:JsonObject,items:Map<Long,CatalogueItem>,metadata:HandbookMetadata,
):List<SheetPatch> {
    sheet.requireOwners(items)
    val id=requireNotNull(entry.referenceId())
    val item=requireNotNull(items[id])
    require(entry["selection_source"].referenceId()==null && item.data["selection_parent_id"].referenceId()==null) {
        "Замените выбранную способность через её набор при повышении уровня."
    }
    val rows=sheet.values[section.field].arrayValue()
    fun key(row:JsonObject)=row.text("uid").ifBlank { row.text("id") }
    val found=rows.singleOrNull { key(it.objectValue())==key(entry) }
    require(found==entry) { "Запись изменилась. Откройте лист заново." }
    val last=rows.count { it.referenceId()==id }==1
    val removed=rows.filterIsInstance<JsonObject>().filter {
        it==entry || last && section==FeatureSection.Class && it["selection_source"].referenceId()==id
    }
    val retained=rows.filterNot { it in removed }
    val changes=mutableListOf(SheetPatch(path=sheetPath("values",section.field),value=JsonArray(retained)))
    if (section==FeatureSection.Feat) changes+=featStatBonusPatches(sheet,entry,null,null)
    val states=sheet.values["states"].arrayValue()
    val next=states.filterNot { raw ->
        val src=raw.objectValue()["source"].objectValue()
        val bucket=src.text("value_id")
        val owner=src["item_id"].referenceId()
        val instance=src.text("entry_key")
        src.text("kind") in setOf("ability","feature_action") &&
            (bucket.isEmpty() || bucket==section.field) && owner!=null &&
            removed.any { it.referenceId()==owner &&
                (if (instance.isNotBlank()) instance==key(it) else retained.none { other -> other.referenceId()==owner }) }
    }
    if (states!=next) changes+=SheetPatch(path=sheetPath("values","states"),value=JsonArray(next))
    return reconcileFeatures(sheet,changes,items,metadata,true)
}
