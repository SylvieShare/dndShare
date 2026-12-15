package ru.dndshare.client.red

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

@Serializable
class RedModifiers(
    val stats:Map<String,Int>,val bases:Map<String,Int>,val maximum:Int,
    val penalty:Int,val initiative:Int,val wound:String,
) {
    fun score(key:String)=stats[key] ?: 0
    fun base(skill:JsonObject)=bases[skill.text("key")] ?: score(skill.text("statKey"))
    val penaltyForWounds get()=penalty
    val condition get()=when(wound) {
        "mortal" -> "Смертельное ранение"
        "serious" -> "Тяжёлое ранение"
        "light" -> "Лёгкое ранение"
        else -> "Без ранений"
    }
}

private fun JsonObject.only(vararg names:String)=JsonObject(filterKeys { it in names })

/** A read-only description of effective character values. The server independently
 * resolves the skill by key and rolls against its own trusted document. */
suspend fun RedPlay.modifiers(engine:SheetEngine):RedModifiers {
    val ids=mutableSetOf<String>()
    fun rows(raw:JsonElement?)=JsonArray(raw.arrayValue().filterIsInstance<JsonObject>().map {
        ids+=it.text("key")
        it.only("uid","key","disabled","equipped","parentUid","phase","active","enabledBonuses","bonuses")
    })
    val health=values["health"].objectValue()
    val projection=buildJsonObject {
        put("stats",values["stats"].objectValue())
        put("humanity",values["humanity"].objectValue().only("current"))
        put("health",buildJsonObject {
            put("current",health["current"].number())
            put("injuries",rows(health["injuries"]))
            put("conditions",rows(health["conditions"]))
        })
        put("cyberware",buildJsonObject {
            put("installations",rows(values["cyberware"].objectValue()["installations"]))
        })
        put("inventory",buildJsonObject {
            put("entries",rows(inventory["entries"]))
        })
        put("roles",JsonArray(roles.map { role -> buildJsonObject {
            put("key",role.text("key"))
            put("rank",role["rank"].number())
            put("choices",role["choices"].objectValue().only("initiative","threatDetection"))
        }}))
    }
    val request=buildJsonObject {
        put("version",1)
        put("system","CYBERPUNK_RED")
        put("values",projection)
        put("red",buildJsonObject {
            put("facts",buildJsonObject {
                for (id in ids) catalogue[id]?.let { item ->
                    put(id,item.facts.only("paired","bonuses","penalty","programClass"))
                }
            })
            put("skills",buildJsonObject {
                for (skill in core.skills) put(skill.text("key"),skill.text("statKey"))
            })
        })
    }
    val raw=WireJson.parseToJsonElement(engine.calculate(request.toString())).jsonObject
    check(raw["version"].number()==1 && raw["red"] is JsonObject) { "Не удалось рассчитать показатели RED." }
    return WireJson.decodeFromJsonElement<RedModifiers>(raw.getValue("red"))
}

fun RedPlay.bonus(uid: String,target: String,implant: Boolean): List<SheetPatch> {
    val section = if (implant) "cyberware" else "inventory"
    val field = if (implant) "installations" else "entries"
    val group = values[section].objectValue()
    val entries = group.records(field)
    val row = entries.findUid(uid)
    require(catalogue[row.text("key")]?.facts?.records("bonuses")?.any {
        it.text("target")==target && it["conditional"]==JsonPrimitive(true)
    }==true)
    val key = JsonPrimitive(target)
    val enabled = row["enabledBonuses"].arrayValue()
    val next = if (key in enabled) enabled.filterNot { it==key } else enabled+key
    val change = row.set("enabledBonuses" to JsonArray(next))
    return listOf(redPatch(section,group.set(field to entries.change(row,change))))
}
