package ru.dndshare.client.character

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

fun interface SheetEngine {
    suspend fun calculate(input:String):String
}

@Serializable
data class CastingScore(val modifier:Int,val attack:Int,val calculated:Int,val save:Int)

/** One request per immutable revision. Never send text, portraits or unrelated inventory. */
class SheetProjection(private val derived:DndDerivedValues,private val partial:Boolean=false) {
    private val sheet=derived.sheet
    private val items=derived.items
    private val values=sheet.values
    private val book=values["spells"].objectValue()
    private val tabs=book["tabs"].arrayValue().filterIsInstance<JsonObject>()
    private val entries=buildMap<String,JsonObject> {
        fun enter(ref:JsonObject,tab:JsonObject?) {
            val key=ref.text("key")
            if (key.isEmpty()) return
            val item=items[ref.referenceId()] ?: return
            val ability=(ref["casting_ability"].referenceId()?.takeIf { it>0 }
                ?: tab?.get("casting_ability").referenceId()) ?: 0L
            require(key !in this) { "Повторяется ключ заклинания." }
            put(key,buildJsonObject {
                put("ability",ability)
                put("attackBonus",tab?.get("attack_bonus").number())
                put("saveBonus",tab?.get("save_bonus").number())
                put("fixed",item.data["damage"].objectValue()["save_dc"].number())
            })
        }
        for (tab in tabs) for (ref in tab["spells"].arrayValue()) enter(ref.objectValue(),tab)
        for (ref in book["grants"].arrayValue().filterIsInstance<JsonObject>())
            enter(ref,tabs.firstOrNull { it.text("key")==ref.text("tab_key") && it.text("key").isNotEmpty() })
    }

    private fun input(items:Map<Long,CatalogueItem>):JsonObject {
        val states=values["states"].arrayValue().filterIsInstance<JsonObject>()
            .filter { it["external_only"]!=JsonPrimitive(true) && it["effect_id"].referenceId()!=null }
        val effects=buildJsonObject {
            for (id in states.mapNotNull { it["effect_id"].referenceId() }.distinct()) {
                val data=items[id]?.data ?: continue
                put(id.toString(),buildJsonObject {
                    if (data["ongoing_damage"]!=null && data["ongoing_damage"]!=JsonNull) put("ongoing_damage",true)
                    put("derived_effects",JsonArray(data["derived_effects"].arrayValue().filter {
                        it.objectValue().text("kind") in setOf("ability_bonus","ability_minimum")
                    }))
                })
            }
        }
        return buildJsonObject {
            put("version",1)
            put("system","DND5")
            put("profile",derived.profile())
            put("entries",JsonObject(this@SheetProjection.entries))
            put("tabs",buildJsonObject {
                for (tab in tabs) {
                    val key=tab.text("key")
                    if (key.isBlank()) continue
                    put(key,buildJsonObject {
                        put("ability",tab["casting_ability"].referenceId() ?: 0L)
                        put("attackBonus",tab["attack_bonus"].number())
                        put("saveBonus",tab["save_bonus"].number())
                    })
                }
            })
            put("effects",effects)
            put("values",buildJsonObject {
                for (id in listOf("STR","DEX","CON","INT","WIS","CHA")) {
                    put(id,values[id].objectValue().checkInputs())
                }
                put("lvl",buildJsonObject { put("level",values["lvl"].objectValue()["level"].number(1)) })
                put("prof_bonus",values["prof_bonus"].objectValue())
                put("stats",values["stats"].objectValue())
                put("hp",buildJsonObject {
                    values["hp"].objectValue()["max"]?.let { put("max",it) }
                })
                for (key in listOf("speed","initiative","exhaustion")) values[key]?.let { put(key,it) }
                put("states",JsonArray(states.filter { !partial || it["effect_id"].referenceId().toString() in effects }.map { state -> buildJsonObject {
                    put("effect_id",requireNotNull(state["effect_id"].referenceId()))
                    put("params",state["params"].objectValue())
                }}))
            })
        }
    }

    suspend fun calculate(engine:SheetEngine):SheetTotals {
        val snapshot=input(items)
        val response=WireJson.parseToJsonElement(engine.calculate(snapshot.toString())).jsonObject
        check(response.text("error")!="missing_effect") { "Не загружены данные активного состояния. Обновите лист." }
        check(response["version"].number()==1 && response["metrics"] is JsonObject) {
            "Не удалось рассчитать показатели листа."
        }
        val result=WireJson.decodeFromJsonElement<SheetTotals>(response)
        check(result.spells.keys==entries.keys && result.metrics.stats.keys==ru.dndshare.client.character.creation.creationStats.toSet())
        return result
    }
}
