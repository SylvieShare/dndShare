package ru.dndshare.client.session

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

fun JsonObject.conditionIds(): List<Long> = get("states").arrayValue().mapNotNull { it.referenceId() }.distinct()

fun EncounterBoard.rosterItems(participants: List<JsonObject>): Set<Long> = buildSet {
    fun instances(value: JsonElement?) {
        for (row in value.arrayValue()) row.objectValue()["effect_id"].referenceId()?.let(::add)
    }
    for (row in rows) {
        row["itemId"].referenceId()?.let(::add)
        addAll(row.conditionIds())
        instances(row["effectInstances"])
    }
    for (player in participants) instances(player["data"].objectValue()["values"].objectValue()["states"])
}

fun EncounterBoard.setConditions(id: String, before: JsonElement?, selected: List<Long>): EncounterBoard = change(id) { row ->
    require(row.text("type") == "npc" && row["states"] == before && (before == null || before is JsonArray))
    require(selected.all { it > 0 } && selected.distinct().size == selected.size)
    val kept = before.arrayValue().filter { it.referenceId() == null || it.referenceId() in selected }
    val existing = kept.mapNotNull { it.referenceId() }.toSet()
    JsonObject(row + ("states" to JsonArray(kept + selected.filterNot { it in existing }.map(::JsonPrimitive))))
}

fun EncounterBoard.editNpcEffect(id: String, original: JsonObject, next: JsonObject?): EncounterBoard = change(id) { row ->
    val instances = row["effectInstances"].arrayValue()
    val uid = original.text("uid")
    require(row.text("type") == "npc" && uid.isNotBlank() &&
        instances.singleOrNull { it.objectValue().text("uid") == uid } == original)
    require(next == null || (next.text("uid") == uid && next["effect_id"] == original["effect_id"]))
    JsonObject(row + ("effectInstances" to JsonArray(instances.mapNotNull { if (it == original) next else it })))
}
