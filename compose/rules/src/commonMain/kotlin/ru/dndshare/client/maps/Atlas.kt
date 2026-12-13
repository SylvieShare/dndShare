package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

data class StopDraft(
    val x: Float, val y: Float, val name: String = "", val note: String = "",
    val chapters: List<Long> = emptyList(), val locations: List<Long> = emptyList(),
) {
    fun json(id: String): JsonObject {
        require(x in 0f..1f && y in 0f..1f && name.length <= 100 && note.length <= 2000)
        for (ids in listOf(chapters, locations))
            require(ids.size <= 64 && ids.size == ids.distinct().size && ids.all { it > 0 })
        return buildJsonObject {
            put("id", id); put("x", x); put("y", y); put("name", name.trim()); put("note", note)
            chapters.firstOrNull()?.let { put("chapterId", it) }
            if (chapters.size > 1) put("additionalChapterIds", JsonArray(chapters.drop(1).map(::JsonPrimitive)))
            if (locations.isNotEmpty()) put("locationIds", JsonArray(locations.map(::JsonPrimitive)))
        }
    }

    companion object {
        fun from(point: JsonObject): StopDraft {
            fun ids(key: String) = point[key].arrayValue().mapNotNull { it.jsonPrimitive.longOrNull }
            return StopDraft(point.decimal("x"), point.decimal("y"), point.text("name"), point.text("note"),
                listOfNotNull(point.text("chapterId").toLongOrNull()) + ids("additionalChapterIds"), ids("locationIds"))
        }
    }
}

/** All visits share one definition, including notes, location and chapter links. */
class Atlas(val source: JsonObject) {
    val routes = source.rows("routes")
    val points = routes.flatMap { it.rows("points") }
    private val byId = points.associateBy { it.text("id") }

    fun resolve(point: JsonObject): JsonObject = byId[point.text("refId")] ?: point
    fun route(id: String) = routes.single { it.text("id") == id }
    private fun path(id: String) = sheetPath("routes") + sheetSelector("id", JsonPrimitive(id))
    private fun newId() = Uuid.random().toString()
    private fun JsonObject.withPoints(points: List<JsonObject>) = JsonObject(this + ("points" to JsonArray(points)))
    private fun replace(id: String, next: JsonObject) = SheetPatch(path = path(id), value = next)

    fun rename(name: String): SheetPatch {
        require(name.trim().length in 1..160)
        return SheetPatch(path = sheetPath("name"), value = JsonPrimitive(name.trim()))
    }

    fun updateRoute(id: String?, name: String, color: String): SheetPatch {
        require(name.trim().length in 1..120 && color.matches(Regex("#[0-9a-fA-F]{6}")))
        require(id != null || routes.size < 64) { "Достигнут предел в 64 маршрута." }
        val uid = id ?: newId()
        val row = buildJsonObject {
            if (id == null) {
                put("id", uid); put("playerIds", JsonArray(emptyList())); put("points", JsonArray(emptyList()))
            } else route(id).forEach { (k, v) -> put(k, v) }
            put("name", name.trim()); put("color", color)
        }
        return if (id == null) SheetPatch("insert", path(uid), row) else replace(id, row)
    }

    fun stop(routeId: String, draft: StopDraft, id: String? = null): SheetPatch {
        if (id == null) return insert(routeId, draft.json(newId()))
        val row = requireNotNull(byId[id])
        require(!row.flag("control"))
        val target = resolve(row).text("id")
        val owner = routes.single { r -> r.rows("points").any { it.text("id") == target } }
        return SheetPatch(path = path(owner.text("id")) + JsonPrimitive("points") +
            sheetSelector("id", JsonPrimitive(target)), value = draft.json(target))
    }

    private fun insert(routeId: String, point: JsonObject, before: String? = null): SheetPatch {
        require(points.size < 1000) { "Достигнут предел в 1 000 точек." }
        val route = route(routeId)
        if (route["points"] !is JsonArray) return replace(routeId, route.withPoints(listOf(point)))
        val selector = sheetSelector("id", point.getValue("id"))
        return SheetPatch("insert", path(routeId) + JsonPrimitive("points") + selector, point,
            beforeId = before?.let(::JsonPrimitive))
    }

    fun visit(routeId: String, id: String): SheetPatch {
        val def = resolve(requireNotNull(byId[id]))
        require(!def.flag("control"))
        return insert(routeId, buildJsonObject {
            put("id", newId()); put("refId", def.text("id")); put("x", 0); put("y", 0)
            put("name", ""); put("note", "")
        })
    }

    fun bend(routeId: String, before: String, x: Float, y: Float): SheetPatch {
        require(x in 0f..1f && y in 0f..1f)
        require(route(routeId).rows("points").indexOfFirst { it.text("id") == before } > 0)
        return insert(routeId, buildJsonObject {
            put("id", newId()); put("control", true); put("x", x); put("y", y); put("name", ""); put("note", "")
        }, before)
    }

    fun move(id: String, x: Float, y: Float): SheetPatch {
        require(x in 0f..1f && y in 0f..1f)
        val target = resolve(requireNotNull(byId[id]))
        val owner = routes.single { target in it.rows("points") }
        val changed = JsonObject(target + mapOf("x" to JsonPrimitive(x), "y" to JsonPrimitive(y)))
        return SheetPatch(path = path(owner.text("id")) + JsonPrimitive("points") +
            sheetSelector("id", target.getValue("id")), value = changed)
    }

    fun reorder(routeId: String, from: Int, to: Int): SheetPatch {
        val route = route(routeId)
        val ordered = route.rows("points").toMutableList()
        require(from in ordered.indices && to in ordered.indices && from != to)
        ordered.add(to, ordered.removeAt(from))
        require(!ordered.first().flag("control") && !ordered.last().flag("control")) {
            "Изгиб должен оставаться между остановками."
        }
        return replace(routeId, route.withPoints(ordered))
    }

    // Promote the first remaining visit when deleting the original stop. All other references follow it.
    fun remove(routeId: String, pointId: String? = null): SheetPatch {
        val owner = route(routeId)
        if (pointId != null) require(owner.rows("points").any { it.text("id") == pointId })
        val next = routes.mapNotNull { row ->
            when {
                row != owner -> row
                pointId == null -> null
                else -> row.withPoints(row.rows("points").filterNot { it.text("id") == pointId }
                    .dropWhile { it.flag("control") }.dropLastWhile { it.flag("control") })
            }
        }
        val kept = next.flatMap { it.rows("points") }.mapTo(mutableSetOf()) { it.text("id") }
        val promoted = mutableMapOf<String, JsonElement>()
        val fixed = next.map { row ->
            row.withPoints(row.rows("points").map { p ->
                val ref = p.text("refId")
                when {
                    ref.isBlank() || ref in kept -> p
                    ref in promoted -> JsonObject(p + ("refId" to promoted.getValue(ref)))
                    else -> {
                        promoted[ref] = p.getValue("id")
                        JsonObject(byId.getValue(ref) + ("id" to p.getValue("id")))
                    }
                }
            })
        }
        return SheetPatch(path = sheetPath("routes"), value = JsonArray(fixed))
    }
}
