package ru.dndshare.preview.sessions

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.creationStats
import ru.dndshare.client.model.*
import ru.dndshare.data.*

internal data class SaveProfile(val request:SheetRollRequest,val derived:DndDerivedValues) {
    fun mode(manual:String)=automaticRollMode(manual,rollEffects(derived,request).first)
    fun prepare(manual:String)=prepareD20Roll(request,derived,manual)
}

private data class TargetSheet(val key:String,val sheet:CharacterSheet,val adjustment:Int)

private fun targetSheet(target:JsonObject,stat:String):TargetSheet {
    val snapshot=target["snapshot"].objectValue()
    val key=requireNotNull(sequenceTargetKey(target))
    require(snapshot.isNotEmpty()) { "Нет данных для расчёта спасброска." }
    if (target.text("kind")=="character") {
        require(snapshot["values"] is JsonObject)
        val sheet=CharacterSheet("DND5",0,snapshot,0,sourceVersion=snapshot.text("rulesVersion").ifBlank { "2014" })
        return TargetSheet(key,sheet,0)
    }
    val actor=snapshot["combatant"].objectValue()
    val monster=snapshot["item"].objectValue()
    val override=actor["override"].objectValue()
    val scores=monster["stats"].objectValue()+override
    val saves=(override["saving_throws"] ?: monster["saving_throws"]).objectValue()
    val base=scores[stat.lowercase()].number(10)
    val adjustment=(saves[stat.lowercase()] as? JsonPrimitive)?.intOrNull?.let { it-abilityModifier(base) } ?: 0
    val values=buildJsonObject {
        for (code in creationStats) put(code,buildJsonObject { put("value",scores[code.lowercase()].number(10)) })
        put("states",JsonArray(actor["effectInstances"].arrayValue()))
    }
    return TargetSheet(key,CharacterSheet("DND5",0,buildJsonObject { put("values",values) },0),adjustment)
}

internal suspend fun saveProfiles(targets:List<JsonObject>,ability:Int,repo:Catalogue,engine:SheetEngine):Map<String,SaveProfile> {
    val code=creationStats[ability-1]
    val sheets=targets.map { targetSheet(it,code) }
    val ids=sheets.flatMap { repo.referenceIds(it.sheet.data) }.toSet()
    val items=repo.sheetItems(ids)
    val metadata=HandbookMetadata(suggests=repo.suggestions(setOf(3L,4L,5L,6L,10L,12L,15L,16L)))
    return sheets.associate { (key,sheet,adjustment)->
        val derived=DndDerivedValues(sheet,items,metadata).evaluate(engine)
        val request=derived.checks(code).save
        key to SaveProfile(request.copy(bonus=request.bonus+adjustment),derived)
    }
}
