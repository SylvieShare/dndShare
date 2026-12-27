package ru.dndshare.client.session

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

enum class EncounterLane { Scene, Players, Reserve }

private fun JsonObject.rank() = text("initiative").toDoubleOrNull()?.takeIf { it.isFinite() } ?: Double.NEGATIVE_INFINITY

/** Reordering a home list must not change initiative, even if some of its members are on stage. */
fun EncounterBoard.laneRows(lane: EncounterLane, home: String = DefaultReserve): List<JsonObject> = when (lane) {
    EncounterLane.Scene -> onStage
    EncounterLane.Players -> rows.filter { it.text("type") == "player" && it.text("position") != "dead" }
    EncounterLane.Reserve -> EncounterReserves(this).members(home).filterNot { it.text("position") == "dead" }
}

fun EncounterBoard.reorder(uid: String, anchor: String, after: Boolean, lane: EncounterLane,
                           home: String = DefaultReserve): EncounterBoard {
    if (uid == anchor) return this
    val list = laneRows(lane, home)
    val actor = list.singleOrNull { it.text("uid") == uid } ?: return this
    if (actor.text("position") == "dead") return this
    val rest = list.filterNot { it === actor }.toMutableList()
    val destination = rest.indexOfFirst { it.text("uid") == anchor }
    if (destination < 0) return this
    val index = destination + if (after) 1 else 0
    rest.add(index, actor)
    if (rest == list) return this
    if (lane == EncounterLane.Scene && active) {
        if (rest.zipWithNext().any { (a,b) -> a.rank() < b.rank() }) return this
        val tier = rest.filter { it.rank() == actor.rank() }.map { it.text("uid") }
        val priorities = tier.withIndex().associate { it.value to it.index }
        return replace(rows.map { row ->
            val priority = priorities[row.text("uid")]
            if (priority == null) row else JsonObject(row + ("tieBreak" to JsonPrimitive(priority)))
        })
    }
    val keys = list.mapTo(mutableSetOf()) { it.text("uid") }
    val reordered = rest.iterator()
    val next = rows.map { if (it.text("uid") in keys) reordered.next() else it }
    if (!active) return replace(next)
    // Historical encounters may have equal or missing tieBreak values. Keep their stable order.
    val stage = onStage.withIndex().associate { it.value.text("uid") to it.index }
    val moved = replace(next)
    if (moved.onStage == onStage) return moved
    return replace(next.map { row ->
        val old = stage[row.text("uid")]
        if (old == null) row else JsonObject(row + ("tieBreak" to JsonPrimitive(old)))
    })
}

fun EncounterBoard.changeLane(uid: String, from: EncounterLane, to: EncounterLane, home: String,
                              roll: (JsonObject) -> Int): EncounterBoard {
    val actor = rows.singleOrNull { it.text("uid") == uid } ?: return this
    if (actor.text("position") == "dead") return this
    val npc = actor.text("type") == "npc"
    return when (to) {
        EncounterLane.Scene -> if (actor.text("position") == "combat") this else move(setOf(uid),"combat",roll)
        EncounterLane.Players -> if (npc || from != EncounterLane.Scene) this else move(setOf(uid),"reserve",roll)
        EncounterLane.Reserve -> {
            val groups = EncounterReserves(this)
            if (!npc || groups.resolve(home) != home) return this
            val assigned = groups.assign(setOf(uid),home)
            if (from == EncounterLane.Scene) assigned.move(setOf(uid),"reserve",roll) else assigned
        }
    }
}
