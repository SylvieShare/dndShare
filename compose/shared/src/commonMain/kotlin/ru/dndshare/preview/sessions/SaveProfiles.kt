package ru.dndshare.preview.sessions

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.session.*
import ru.dndshare.preview.participantName
import ru.dndshare.client.model.*
import ru.dndshare.data.*

internal data class SaveProfile(val request:SheetRollRequest,val derived:DndDerivedValues) {
    fun mode(manual:String)=automaticRollMode(manual,rollEffects(derived,request).first)
    fun prepare(manual:String)=prepareD20Roll(request,derived,manual)
}

internal data class TargetSheet(val key:String,val sheet:CharacterSheet,val adjustment:Int)

internal fun targetSheet(key:String, snapshot:JsonObject, character:Boolean, stat:String):TargetSheet {
    require(snapshot.isNotEmpty()) { "Нет данных для расчёта спасброска." }
    if (character) {
        require(snapshot["values"] is JsonObject)
        val sheet=CharacterSheet("DND5",0,snapshot,0,sourceVersion=snapshot.text("rulesVersion").ifBlank { "2014" })
        return TargetSheet(key,sheet,0)
    }
    val actor=snapshot["combatant"].objectValue()
    val monster=snapshot["item"].objectValue()
    val override=actor["override"].objectValue()
    val scores=monster + monster["stats"].objectValue()+override
    val saves=monster["combat"].objectValue()["saving_throws"].objectValue() +
        monster["saving_throws"].objectValue() + override["saving_throws"].objectValue()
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
    val sheets=targets.map { targetSheet(requireNotNull(sequenceTargetKey(it)), it["snapshot"].objectValue(),
        it.text("kind") == "character", code) }
    return profiles(sheets,code,true,repo,engine)
}

private suspend fun profiles(sheets:List<TargetSheet>,code:String,save:Boolean,repo:Catalogue,engine:SheetEngine):Map<String,SaveProfile> {
    val ids=sheets.flatMap { repo.referenceIds(it.sheet.data) }.toSet()
    val items=repo.sheetItems(ids)
    val metadata=HandbookMetadata(suggests=repo.suggestions(setOf(3L,4L,5L,6L,10L,12L,15L,16L)))
    return sheets.associate { (key,sheet,adjustment)->
        val derived=DndDerivedValues(sheet,items,metadata).evaluate(engine)
        val checks=derived.checks(code)
        val request=if (save) checks.save.copy(bonus=checks.save.bonus+adjustment) else checks.ability
        key to SaveProfile(request,derived)
    }
}

internal suspend fun prepareChallenge(
    rows: List<JsonObject>, participants: List<JsonObject>, ability: String, title: String, save: Boolean,
    red: Boolean, repo: Catalogue, engine: SheetEngine, previous: JsonObject? = null, mode: String = "",
): List<ChallengeRoll> {
    val roster = participants.associateBy { it["charId"].referenceId() }
    val models = repo.sheetItems(rows.mapNotNull { it["itemId"].referenceId() }.toSet())
    val actors = combatActors(rows, roster, models)
    if (red) return rows.map { row ->
        val member = roster[row["charId"].referenceId()]
        val stats = member?.get("data").objectValue()["values"].objectValue()["stats"].objectValue()
        val score = (stats[ability] ?: row["override"].objectValue()["redStats"].objectValue()[ability]).number()
        redChallengeRoll(actors.getValue(row.text("uid")), "$title · RED", score)
    }
    val index = creationStats.indexOf(ability)
    require(index >= 0)
    val label = title + if (save) ", спасбросок" else ", проверка"
    if (previous != null) {
        val suffix = if (mode == "advantage") "с преимуществом" else "с помехой"
        return listOf(extraChallengeRoll(actors.values.single(), previous, index + 1L, "$label $suffix", mode))
    }
    val sheets = rows.map { row ->
        val uid = row.text("uid")
        val member = roster[row["charId"].referenceId()]
        val snapshot = if (member != null) member["data"].objectValue() else buildJsonObject {
            put("combatant", row)
            row["itemId"].referenceId()?.let { id ->
                put("item", models[id]?.data ?: throw Problem(409, "Не найдены характеристики существа. Обновите бестиарий."))
            }
        }
        targetSheet(uid, snapshot, member != null, ability)
    }
    return profiles(sheets, ability, save, repo, engine).map { (uid, profile) ->
        val request = profile.request.copy(title = label)
        ChallengeRoll(actors.getValue(uid), prepareD20Roll(request, profile.derived))
    }
}

internal fun combatActors(rows: List<JsonObject>, roster: Map<Long?,JsonObject>, models: Map<Long,CatalogueItem>) =
    rows.associate { row ->
        val uid = row.text("uid")
        val item = row["itemId"].referenceId()
        val member = if (row.text("type") == "player") requireNotNull(roster[row["charId"].referenceId()]) else null
        val name = member?.participantName() ?: row["override"].objectValue().text("name").ifBlank {
            models[item]?.name ?: row.text("name").ifBlank { "Существо" }
        }
        uid to ChallengeActor(uid, name, member?.text("charUuid"), item, row.text("markerLetter"), row.text("iconColor"))
    }
