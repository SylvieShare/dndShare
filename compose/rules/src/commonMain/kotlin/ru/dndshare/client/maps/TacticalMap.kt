package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class TacticalMap(val source: JsonObject) {
    val document = source.getValue("document").jsonObject
    val state = source.getValue("state").jsonObject
    val tokens = state.rows("tokens")
    val zones = state["zones"].objectValue()
    val objects = state["objects"].objectValue()

    val scene get() = JsonObject(document + mapOf(
        "tokens" to JsonArray(tokens),
        "objects" to JsonArray(document.rows("objects").map { row ->
            val id = row.text("id")
            if (id in objects) JsonObject(row + ("open" to objects.getValue(id))) else row
        })
    ))

    private fun set(field: String, value: JsonElement) = SheetPatch(path = sheetPath("state", field), value = value)

    fun fog(enabled: Boolean) = set("fog", JsonPrimitive(enabled))
    fun visibility(zoneId: String?, value: String): SheetPatch {
        require(value in setOf("hidden","explored","visible"))
        if (zoneId == null) return set("defaultVisibility", JsonPrimitive(value))
        require(document.rows("zones").any { it.text("id") == zoneId })
        return set("zones", JsonObject(zones + (zoneId to JsonPrimitive(value))))
    }

    fun toggle(id: String): SheetPatch {
        val target = scene.rows("objects").single { it.text("id") == id }
        require(target.text("kind") in interactiveProps)
        return set("objects", JsonObject(objects + (id to JsonPrimitive(!target.flag("open")))))
    }

    fun area(id: String, field: String, value: Boolean): SheetPatch {
        require(field in setOf("hidden", "fog") && document.rows("areas").any { it.text("id") == id })
        val path = sheetPath("document","areas") + sheetSelector("id",JsonPrimitive(id)) + JsonPrimitive(field)
        return SheetPatch(path = path, value = JsonPrimitive(value))
    }

    private fun path(id: String) = sheetPath("state","tokens") + sheetSelector("id", JsonPrimitive(id))
    private fun token(id: String) = tokens.single { it.text("id") == id }
    private fun position(x: Float, y: Float) {
        require(x in 0f..document.decimal("width") && y in 0f..document.decimal("height"))
    }

    fun place(name: String, color: String, x: Float, y: Float, size: Float, hidden: Boolean,
              kind: String = "marker", ref: String = ""): SheetPatch {
        require(tokens.size < 250 && name.trim().length in 1..100 && color.matches(Regex("#[0-9a-fA-F]{6}")))
        require(size in .5f..8f && kind in listOf("marker","player","creature") && ref.length <= 100)
        position(x,y)
        val id = Uuid.random().toString()
        return SheetPatch("insert", path(id), buildJsonObject {
            put("id",id); put("name", name.trim()); put("kind",kind); put("ref",ref)
            put("color",color); put("x",x); put("y",y); put("size",size)
            put("hidden",hidden); put("physical",false)
        })
    }

    fun move(id: String, x: Float, y: Float): SheetPatch {
        position(x, y)
        val row = token(id).filterKeys { it !in setOf("placement", "anchorOffset", "dead") }
        val value = JsonObject(row + mapOf("x" to JsonPrimitive(x), "y" to JsonPrimitive(y)))
        return SheetPatch(path = path(id), value = value)
    }

    fun hide(id: String, hidden: Boolean): SheetPatch {
        token(id)
        return SheetPatch(path = path(id) + JsonPrimitive("hidden"), value = JsonPrimitive(hidden))
    }

    fun remove(id: String): SheetPatch {
        token(id)
        return SheetPatch("remove", path(id))
    }
}
