package ru.dndshare.client.session

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*

data class TargetSheet(val key:String,val sheet:CharacterSheet,val adjustment:Int,val npcArmorBase:Int?=null)

fun JsonObject.npcArmorBase():Int? {
    val override=this["combatant"].objectValue()["override"].objectValue()["ac"]
    val base=override?.takeUnless { it==JsonNull } ?: this["item"].objectValue()["combat"].objectValue()["ac"]
    return (base as? JsonPrimitive)?.intOrNull
}

fun targetSheet(key:String, snapshot:JsonObject, character:Boolean, stat:String):TargetSheet {
    require(snapshot.isNotEmpty()) { "Нет данных для расчёта спасброска." }
    if (character) {
        require(snapshot["values"] is JsonObject)
        val sheet=CharacterSheet("DND5",0,snapshot,0,sourceVersion=snapshot.text("rulesVersion").ifBlank { "2014" })
        return TargetSheet(key,sheet,0)
    }
    val actor=snapshot["combatant"].objectValue()
    val monster=snapshot["item"].objectValue()
    val override=actor["override"].objectValue()
    val scores=monster + monster["combat"].objectValue() + monster["stats"].objectValue()+override
    val saves=monster["combat"].objectValue()["saving_throws"].objectValue() +
        monster["saving_throws"].objectValue() + override["saving_throws"].objectValue()
    val base=scores[stat.lowercase()].number(10)
    val adjustment=(saves[stat.lowercase()] as? JsonPrimitive)?.intOrNull?.let { it-abilityModifier(base) } ?: 0
    val values=buildJsonObject {
        for (code in creationStats) put(code,buildJsonObject { put("value",scores[code.lowercase()].number(10)) })
        put("states",JsonArray(actor["effectInstances"].arrayValue()))
        put("defenses",buildJsonArray {
            for ((key,kind) in listOf("damage_immunities" to "immunity","damage_resistances" to "resistance",
                "damage_vulnerabilities" to "vulnerability")) {
                for (id in monster[key].arrayValue().mapNotNull { it.referenceId() })
                    add(buildJsonObject { put("damage_type",id); put("kind",kind) })
            }
        })
        put("hp", buildJsonObject {
            val max=override["hp"].number(monster["combat"].objectValue()["hp"].number(monster["hp"].number()))
            put("max",max)
            put("current",actor["hpCurrent"].number(max))
            put("temp",actor["hpTemp"].number())
        })
    }
    return TargetSheet(key,CharacterSheet("DND5",0,buildJsonObject { put("values",values) },0),adjustment,snapshot.npcArmorBase())
}

/** The roster carries the edition alongside the character document. */
fun participantTargetSheet(key:String, participant:JsonObject, stat:String):TargetSheet {
    val profile=targetSheet(key,participant["data"].objectValue(),true,stat)
    return profile.copy(sheet=profile.sheet.copy(
        sourceVersion=participant.text("sourceVersion").ifBlank { profile.sheet.sourceVersion },
        sourceVersionId=participant["sourceVersionId"].referenceId(),
    ))
}

/** Bind a single NPC instance to the same status rules used by character sheets. */
class NpcEffectTarget(val row: JsonObject, original: JsonObject, val items: Map<Long,CatalogueItem>) {
    val uid = row.text("uid")
    private val id = original.text("uid")
    private val model = items[row["itemId"].referenceId()]
    private val snapshot = buildJsonObject {
        put("combatant",row)
        model?.let { put("item",it.data) }
    }
    fun profile(code: String) = targetSheet(uid,snapshot,false,code)
    val sheet = profile("DEX").sheet
    val mechanic: StatusMechanic

    init {
        require(row.text("type") == "npc" && uid.isNotBlank() && id.isNotBlank())
        require(row["effectInstances"].arrayValue().singleOrNull { it.objectValue().text("uid") == id } == original)
        mechanic = requireNotNull(statusMechanic(sheet,items,id))
    }

    private fun update(board: EncounterBoard, states: JsonArray, hp: JsonObject? = null) = board.change(uid) {
        require(it == row) { "Существо изменилось. Откройте эффект заново." }
        JsonObject(row.toMutableMap().apply {
            put("effectInstances",states)
            if (hp != null) {
                put("hpCurrent",hp.getValue("current"))
                put("hpTemp",hp.getValue("temp"))
            }
        })
    }

    fun setDifficulty(board: EncounterBoard, dc: Int): EncounterBoard {
        val patch = setStatusParameter(sheet,items,id,buildJsonObject { put("key","save_dc"); put("value",dc) })
        return update(board,requireNotNull(patch.value).jsonArray)
    }

    fun resolve(board: EncounterBoard, binding: StatusRollBinding, total: Int): EncounterBoard {
        require(binding.uid == id && (model != null || row["itemId"].referenceId() == null))
        val follow = mechanic.effect.data["on_end_effect"].referenceId()
        require(follow == null || items[follow]?.typeId == 15L) { "Дождитесь загрузки следующего эффекта." }
        if (binding.action != "damage") return update(board,statusSaveOutcomes(sheet,items,binding).resolve(total))
        require(row.npcHealth(model) != null) { "Укажите хиты существа перед применением урона." }
        val values = applySheetPatches(sheet.data,statusDamagePatches(sheet,items,binding,total)).getValue("values").jsonObject
        return update(board,values.getValue("states").jsonArray,values.getValue("hp").jsonObject)
    }
}
