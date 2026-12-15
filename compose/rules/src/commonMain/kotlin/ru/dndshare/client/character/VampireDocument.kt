package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

val woundLevels = listOf("Царапина" to "", "Травма" to "−1", "Ранение" to "−1",
    "Тяжёлое ранение" to "−2", "Изуродован" to "−2", "Искалечен" to "−5", "Недееспособен" to "X")
private val marks = listOf("", "bashing", "lethal", "aggravated")

fun nextWound(values: JsonObject, index: Int): JsonArray {
    require(index in woundLevels.indices)
    val existing = values["health"].arrayValue()
    return JsonArray(List(maxOf(woundLevels.size, existing.size)) { i ->
        val old = existing.getOrNull(i) ?: JsonPrimitive("")
        if (index != i) old else {
            val value = (old as? JsonPrimitive)?.contentOrNull.orEmpty()
            JsonPrimitive(marks[(marks.indexOf(value) + 1) % marks.size])
        }
    })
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
