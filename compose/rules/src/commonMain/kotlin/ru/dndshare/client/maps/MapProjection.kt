package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import kotlin.math.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

// The public endpoint returns full geometry. Resolve visibility before loading any mesh.
// Only whole, visible grid cells enter the preview. Explored cells and partial rectangles stay dark.
fun playerScene(document: JsonObject, state: JsonObject, models: Map<String, TileModel>): JsonObject {
    val width = document["width"].number()
    val height = document["height"].number()
    if (width !in 2..160 || height !in 2..160 || document.text("kind") != "tiles" ||
        state["fog"] !is JsonPrimitive || state["fog"]?.jsonPrimitive?.booleanOrNull == null) return buildJsonObject {}
    val fog = state.flag("fog")
    val mask = BooleanArray(width * height) { !fog || state.text("defaultVisibility") == "visible" }
    fun clear(x: Int, y: Int) = x in 0 until width && y in 0 until height && mask[y * width + x]
    if (fog) {
        val zones = state["zones"].objectValue()
        for (zone in document.rows("zones").sortedBy { zones.text(it.text("id")) == "visible" }) {
            val show = zones.text(zone.text("id")) == "visible"
            for (cell in zone["cells"].arrayValue()) {
                val index = cell.number(-1)
                if (index in mask.indices) mask[index] = show
            }
            for (r in zone.rows("rects")) {
                fun start(n: Float, limit: Int) = (if (show) ceil(n) else floor(n)).toInt().coerceIn(0, limit)
                fun end(n: Float, limit: Int) = (if (show) floor(n) else ceil(n)).toInt().coerceIn(0, limit)
                val x0 = start(r.decimal("x"), width)
                val y0 = start(r.decimal("y"), height)
                val x1 = end(r.decimal("x") + r.decimal("width"), width)
                val y1 = end(r.decimal("y") + r.decimal("height"), height)
                for (y in y0 until y1) for (x in x0 until x1) mask[y * width + x] = show
            }
        }
    }
    val dark = document.rows("areas").filter { it.flag("hidden") || it.flag("fog") }
    val hiddenTiles = dark.flatMap { it["tileIds"].arrayValue() }.toSet()
    val hiddenObjects = dark.flatMap { it["objectIds"].arrayValue() }.toSet()
    val tiles = document.tileViews(models)
    if (tiles.size != document.rows("tiles").size) return buildJsonObject {}
    for (tile in tiles) {
        if (tile.width !in 1..160 || tile.height !in 1..160) return buildJsonObject {}
        if (JsonPrimitive(tile.id) in hiddenTiles) for (y in tile.y until tile.y + tile.height)
            for (x in tile.x until tile.x + tile.width) if (clear(x, y)) mask[y*width+x] = false
    }
    val visible = tiles.filter { tile ->
        (tile.y until tile.y + tile.height).all { y -> (tile.x until tile.x + tile.width).all { x -> clear(x, y) } }
    }.mapTo(mutableSetOf()) { it.id }

    fun show(item: JsonObject): Boolean {
        val anchor = item["placement"].objectValue().text("tileId")
        return (anchor.isBlank() || anchor in visible) &&
            clear(floor(item.decimal("x", -1f)).toInt(), floor(item.decimal("y", -1f)).toInt())
    }
    val objects = state["objects"].objectValue()
    return buildJsonObject {
        for (key in listOf("version", "kind", "width", "height", "grid")) document[key]?.let { put(key, it) }
        put("tiles", JsonArray(document.rows("tiles").filter { it.text("id") in visible }))
        put("objects", JsonArray(document.rows("objects").filter { it["id"] !in hiddenObjects && show(it) }.map {
            val override = objects[it.text("id")]
            if (override != null) JsonObject(it + ("open" to override)) else it
        }))
        put("tokens", JsonArray(state.rows("tokens").filter { !it.flag("hidden") && !it.flag("physical") && show(it) }))
    }
}
