package ru.dndshare.client.character

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.character.creation.creationStats
import ru.dndshare.client.model.*

@Serializable
data class ClassOption(val level:Int,val improvement:Boolean,val missing:List<List<String>>,val die:Int)

@Serializable
data class AdvancementPolicy(
    val level:Int,val classes:Map<String,ClassOption>,val health:Map<String,List<Int>>,
) {
    fun gain(face:Int,roll:Int?):Int {
        val options=health.getValue(face.toString())
        return options.getOrNull(roll ?: 0) ?: options.first()
    }
}

/** Project static class rules and permanent stats exactly once when opening the wizard. */
suspend fun advancementPolicy(sheet:CharacterSheet,items:Map<Long,CatalogueItem>,engine:SheetEngine):AdvancementPolicy {
    val input=buildJsonObject {
        put("version",1)
        put("system","DND5")
        put("values",buildJsonObject {
            put("lvl",buildJsonObject { put("level",sheet.values["lvl"].objectValue()["level"].number(1)) })
            for (id in creationStats) put(id,buildJsonObject {
                sheet.values[id].objectValue()["value"]?.let { put("value",it) }
            })
        })
        put("advance",buildJsonObject {
            put("existing",buildJsonObject {
                for (raw in sheet.values["classes"].arrayValue()) {
                    val id=raw.referenceId() ?: continue
                    put(id.toString(),raw.objectValue()["level"].number())
                }
            })
            put("classes",buildJsonObject {
                for ((id,item) in items) {
                    if (item.typeId!=9L && item.typeId!=17L) continue
                    put(id.toString(),buildJsonObject {
                        put("name",item.nameEn.orEmpty())
                        put("subclass",item.typeId==17L)
                        put("levels",item.data.text("asi_levels"))
                        put("die",item.data.text("hit_die").filter(Char::isDigit).toIntOrNull() ?: 0)
                    })
                }
            })
        })
    }
    val raw=WireJson.parseToJsonElement(engine.calculate(input.toString())).jsonObject
    check(raw["version"].number()==1 && raw["advance"] is JsonObject) { "Не удалось рассчитать повышение уровня." }
    return WireJson.decodeFromJsonElement<AdvancementPolicy>(raw.getValue("advance"))
}
