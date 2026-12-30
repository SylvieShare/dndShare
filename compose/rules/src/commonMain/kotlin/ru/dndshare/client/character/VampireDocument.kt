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
        require(values.canChangeVampireWound(index)) { "Неизвестный формат ранения." }
        val old=values["health"].arrayValue()
        return JsonArray(List(maxOf(old.size,woundLevels.size)) { i ->
            if (i==index) JsonPrimitive(nextMarks[i]) else old.getOrNull(i) ?: JsonPrimitive("")
        })
    }
}

suspend fun vampireTotals(values:JsonObject,engine:SheetEngine):VampireTotals {
    val input=buildJsonObject {
        put("version",SheetProtocol)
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
    val raw=engine.result(input,"vampire")
    val result=WireJson.decodeFromJsonElement<VampireTotals>(raw.getValue("vampire"))
    check(result.maximum>=1 && result.current in 0..result.maximum && result.nextMarks.size==woundLevels.size)
    return result
}
private fun JsonElement?.emptyField()=this==null || this==JsonNull

fun JsonObject.canChangeVampireWound(index:Int):Boolean {
    if (index !in woundLevels.indices) return false
    val pool=this["health"]
    if (!pool.emptyField() && pool !is JsonArray) return false
    val mark=pool.arrayValue().getOrNull(index)
    return mark.emptyField() || mark is JsonPrimitive && mark.content in listOf("","bashing","lethal","aggravated")
}

fun JsonObject.vampireBloodPool():JsonObject? {
    val raw=this["blood_pool"]
    if (raw.emptyField()) return JsonObject(emptyMap())
    if (raw !is JsonObject) return null
    if (!raw["max"].emptyField() && raw["max"].number(0)<1) return null
    if (!raw["current"].emptyField() && raw["current"].number(-1)<0) return null
    return raw
}

fun JsonElement?.vampirePoints(maximum:Int):Int? =
    if (emptyField()) 0 else number(-1).takeIf { it in 0..maximum }

/** A missing slot is editable. An opaque imported row is neither free nor safe to replace. */
fun JsonObject.vampireRankEntry(key:String,index:Int):JsonObject? {
    require(key in setOf("disciplines","backgrounds") && index in 0..4)
    val raw=this[key]
    if (!raw.emptyField() && raw !is JsonArray) return null
    val entry=raw.arrayValue().getOrNull(index)
    if (entry.emptyField()) return JsonObject(emptyMap())
    if (entry !is JsonObject || entry.isNotEmpty() && "name" !in entry && "value" !in entry) return null
    val name=entry["name"]
    if (!name.emptyField() && (name as? JsonPrimitive)?.isString!=true) return null
    return entry.takeIf { it["value"].vampirePoints(5)!=null }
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
    val current=requireNotNull(values.vampireRankEntry(key,row)) { "Неизвестный формат строки." }
    val before=values[key].arrayValue()
    val blank=buildJsonObject { put("name","");put("value",0) }
    val updated=buildJsonObject {
        current.forEach { (field,value)->put(field,value) }
        if (name!=null || "name" !in current) put("name",name.orEmpty())
        if (points!=null || "value" !in current) put("value",points ?: 0)
    }
    return JsonArray(List(maxOf(5,before.size)) { index ->
        if (index==row) updated else before.getOrNull(index) ?: blank
    })
}

fun vampireIdentity(draft: Map<String, String>): JsonObject = buildJsonObject {
    for (field in listOf("clan", "mask", "sire", "nature", "persona", "clan_weakness", "notes")) {
        draft[field]?.trim()?.takeIf(String::isNotEmpty)?.let { put(field, it) }
    }
}
