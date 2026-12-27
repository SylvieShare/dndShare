package ru.dndshare.client.session

import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

val npcSides = linkedMapOf("enemy" to "Противник", "ally" to "Союзник", "neutral" to "Нейтральный", "minion" to "Прислужник")
private fun JsonObject.letter() = text("markerLetter").trim().uppercase().singleOrNull()?.takeIf { it in 'A'..'Z' }

/** Keep existing unique markers before allocating any missing letters. */
internal fun List<JsonObject>.withNpcLetters(): List<JsonObject> {
    val used = mutableSetOf<Char>()
    val kept = mutableSetOf<String>()
    for (row in this) {
        if (row.text("type") != "npc") continue
        val letter = row.letter() ?: continue
        if (used.add(letter)) kept += row.text("uid")
    }
    return map { row ->
        if (row.text("type") != "npc") return@map row
        val marker = if (row.text("uid") in kept) row.letter() else ('A'..'Z').firstOrNull { used.add(it) }
        if (marker == null) JsonObject(row - "markerLetter")
        else JsonObject(row + ("markerLetter" to JsonPrimitive(marker.toString())))
    }
}

fun EncounterBoard.configureNpc(id: String, note: String, side: String, color: String, marker: String): EncounterBoard {
    val original = rows.single { it.text("uid") == id && it.text("type") == "npc" }
    require(side.isBlank() || side in npcSides)
    require(color == original.text("iconColor") || color.isEmpty() || color.matches(Regex("#[0-9a-fA-F]{6}")))
    val next = marker.singleOrNull()
    require(next == null && marker.isEmpty() || next != null && next in 'A'..'Z')
    val prior = original.letter()
    val updated = rows.map { row ->
        when {
            row === original -> JsonObject(row.toMutableMap().apply {
                for ((key, value) in listOf("note" to note, "side" to side, "iconColor" to color, "markerLetter" to marker))
                    if (value.isEmpty()) remove(key) else put(key, JsonPrimitive(value))
            })
            next != null && next != prior && row.text("type") == "npc" && row.letter() == next ->
                if (prior == null) JsonObject(row - "markerLetter")
                else JsonObject(row + ("markerLetter" to JsonPrimitive(prior.toString())))
            else -> row
        }
    }
    return replace(if (prior == next) updated else updated.withNpcLetters())
}

fun EncounterBoard.copyNpc(id: String, count: Int): EncounterBoard {
    val original = rows.single { it.text("uid") == id && it.text("type") == "npc" }
    require(count in 1..20 && rows.size + count <= 2000)
    val start = rows.maxOfOrNull { it["tieBreak"].number() } ?: 0
    val copies = List(count) { index -> JsonObject(original.toMutableMap().apply {
        put("uid", JsonPrimitive(Uuid.random().toString()))
        put("position", JsonPrimitive("reserve"))
        put("initiative", JsonNull)
        put("surprised", JsonPrimitive(false))
        put("hpDsSuccess", JsonPrimitive(0))
        put("hpDsFailure", JsonPrimitive(0))
        put("tieBreak", JsonPrimitive(start + index + 1))
        put("impactHistory", JsonArray(emptyList()))
        remove("defeatedOnScene")
        remove("markerLetter")
    }) }
    return replace((rows + copies).withNpcLetters())
}

fun EncounterBoard.removeNpcs(ids: Set<String>): EncounterBoard {
    require(ids.isNotEmpty() && rows.count { it.text("type") == "npc" && it.text("uid") in ids } == ids.size)
    return replace(rows.filterNot { it.text("type") == "npc" && it.text("uid") in ids })
}
