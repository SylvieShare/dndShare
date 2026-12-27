package ru.dndshare.client.session

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import kotlin.uuid.Uuid

const val DefaultReserve = "default"
data class ReserveTab(val id: String, val name: String)

/** Home membership is independent of scene membership and initiative. */
class EncounterReserves(private val board: EncounterBoard) {
    private val raw = board.data["reserveTabs"].arrayValue()
    val tabs = buildList {
        add(ReserveTab(DefaultReserve, "Запас"))
        val seen = mutableSetOf(DefaultReserve)
        for (entry in raw) {
            val row = entry.objectValue()
            val id = row.text("id")
            val title = row.text("name").trim()
            if (id.isNotBlank() && title.isNotEmpty() && seen.add(id)) add(ReserveTab(id, title))
        }
    }
    private val ids = tabs.mapTo(mutableSetOf()) { it.id }
    fun resolve(id: String) = if (id in ids) id else DefaultReserve
    fun home(row: JsonObject) = resolve(row.text("reserveTabId"))
    fun members(id: String) = board.rows.filter { it.text("type") == "npc" && home(it) == resolve(id) }
    fun suggestedName(): String {
        val names = tabs.mapTo(mutableSetOf()) { it.name }
        return generateSequence(2) { it + 1 }.map { "Запас $it" }.first { it !in names }
    }

    private fun title(value: String) = value.trim().also {
        require(it.isNotBlank() && it.length <= 255) { "Название запаса должно содержать от 1 до 255 символов." }
    }

    private fun update(entries: List<JsonElement>, rows: List<JsonObject> = board.rows) =
        EncounterBoard(JsonObject(board.data + buildJsonObject {
            put("reserveTabs", JsonArray(entries))
            if (rows != board.rows) put("combatants", JsonArray(rows))
        }))

    fun create(name: String, id: String = Uuid.random().toString()): EncounterBoard {
        require(id.isNotBlank() && id.trim() == id && id.encodeToByteArray().size <= 128 && id !in ids)
        return update(raw + buildJsonObject { put("id", id); put("name", title(name)) })
    }

    fun rename(id: String, name: String): EncounterBoard {
        require(id in ids && id != DefaultReserve)
        val label = JsonPrimitive(title(name))
        return update(raw.map { value ->
            val row = value.objectValue()
            if (row.text("id") != id) value else JsonObject(row + ("name" to label))
        })
    }

    fun remove(id: String): EncounterBoard {
        require(id in ids && id != DefaultReserve)
        return update(raw.filterNot { it.objectValue().text("id") == id }, board.rows.map { row ->
            if (row.text("type") == "npc" && row.text("reserveTabId") == id) JsonObject(row - "reserveTabId") else row
        })
    }

    fun assign(selected: Set<String>, id: String): EncounterBoard {
        require(id in ids)
        val targets = board.rows.filter { it.text("uid") in selected }
        require(targets.size == selected.size && targets.all { it.text("type") == "npc" })
        val rows = board.rows.map { row ->
            if (row.text("uid") !in selected) row
            else if (id == DefaultReserve) JsonObject(row - "reserveTabId")
            else JsonObject(row + ("reserveTabId" to JsonPrimitive(id)))
        }
        return EncounterBoard(JsonObject(board.data + ("combatants" to JsonArray(rows))))
    }
}

/** Limit assignment to new IDs, even when the import also reconciled player rows. */
fun EncounterBoard.addToReserve(home: String, create: (EncounterBoard) -> EncounterBoard): EncounterBoard {
    val result = create(this)
    if (home == DefaultReserve) return result
    val existing = rows.mapTo(mutableSetOf()) { it.text("uid") }
    val added = result.rows.filter { it.text("type") == "npc" && it.text("uid") !in existing }
    return EncounterReserves(result).assign(added.mapTo(mutableSetOf()) { it.text("uid") }, home)
}

class EncounterTargets(board: EncounterBoard, selection: Set<String>) {
    val rows = board.rows.filter { it.text("uid") in selection }
    val npcs = rows.filter { it.text("type") == "npc" }.mapTo(mutableSetOf()) { it.text("uid") }
    fun moving(destination: String): Set<String> {
        require(destination in setOf("reserve", "combat", "dead"))
        return rows.filter { it.text("position") !in setOf("dead", destination) }
            .mapTo(mutableSetOf()) { it.text("uid") }
    }
}
