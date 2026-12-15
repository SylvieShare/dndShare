package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

val woundLevels = listOf("Царапина" to "", "Травма" to "−1", "Ранение" to "−1",
    "Тяжёлое ранение" to "−2", "Изуродован" to "−2", "Искалечен" to "−5", "Недееспособен" to "X")
@kotlinx.serialization.Serializable
data class VampireTotals(
    val maximum:Int,val current:Int,val lastWound:Int,val nextMarks:List<String>,
    val earned:Long?,val spent:Long?,val available:Long?,
) {
    fun nextWound(values:JsonObject,index:Int):JsonArray {
        require(index in woundLevels.indices && nextMarks.size==woundLevels.size)
        val old=values["health"].arrayValue()
        return JsonArray(List(maxOf(old.size,woundLevels.size)) { i ->
            if (i==index) JsonPrimitive(nextMarks[i]) else old.getOrNull(i) ?: JsonPrimitive("")
        })
    }
}

suspend fun vampireTotals(values:JsonObject,engine:SheetEngine):VampireTotals {
    val input=buildJsonObject {
        put("version",1)
        put("system","VTM20")
        put("values",buildJsonObject {
            val blood=values["blood_pool"].objectValue()
            put("blood_pool",JsonObject(blood.filterKeys { it=="max" || it=="current" }))
            put("health",JsonArray(values["health"].arrayValue().take(woundLevels.size)))
            for (field in listOf("xp_total","xp_spent")) {
                val score=ScoreDraft.read(values[field])
                if (score==null) put(field,"invalid")
                else put(field,buildJsonObject {
                    put("base",score.base.toInt())
                    put("bonuses",JsonArray(score.rows.map { JsonPrimitive(it.amount.toInt()) }))
                })
            }
        })
    }
    val raw=WireJson.parseToJsonElement(engine.calculate(input.toString())).jsonObject
    check(raw["version"].number()==1 && raw["vampire"] is JsonObject) { "Не удалось рассчитать показатели V20." }
    val result=WireJson.decodeFromJsonElement<VampireTotals>(raw.getValue("vampire"))
    check(result.maximum>=1 && result.current in 0..result.maximum && result.nextMarks.size==woundLevels.size)
    return result
}
fun changeBlood(pool: JsonObject, max: Int, current: Int): JsonObject {
    require(max > 0)
    return JsonObject(pool + mapOf("max" to JsonPrimitive(max), "current" to JsonPrimitive(current.coerceIn(0, max))))
}

fun editVampireRow(
    values: JsonObject, key: String, row: Int, name: String? = null, points: Int? = null,
): JsonArray {
    require(key in setOf("disciplines", "backgrounds") && row in 0..4)
    require(points == null || points in 0..5)
    val before = values[key].arrayValue()
    return JsonArray(List(maxOf(5, before.size)) { index ->
        val current = before.getOrNull(index).objectValue()
        if (index != row && current.isNotEmpty()) current else JsonObject(current + mapOf(
            "name" to JsonPrimitive(if (index == row && name != null) name else current.text("name")),
            "value" to JsonPrimitive(if (index == row && points != null) points else current["value"].number()),
        ))
    })
}

fun vampireIdentity(draft: Map<String, String>): JsonObject = buildJsonObject {
    for (field in listOf("clan", "mask", "sire", "nature", "persona", "clan_weakness", "notes")) {
        draft[field]?.trim()?.takeIf(String::isNotEmpty)?.let { put(field, it) }
    }
}
