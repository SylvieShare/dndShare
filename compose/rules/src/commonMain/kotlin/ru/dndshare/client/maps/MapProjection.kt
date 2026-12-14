package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import kotlin.math.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

data class PlayerMap(val scene: JsonObject,val mask: FogGrid?)

fun playerScene(document: JsonObject,state: JsonObject,models: Map<String,TileModel>) =
    playerMap(document,state,models).scene

// Filter before any asset lookup. Exploring a cell reveals terrain, never a marker or interactive object.
fun playerMap(document: JsonObject, state: JsonObject, models: Map<String, TileModel>): PlayerMap {
    fun blank() = PlayerMap(JsonObject(emptyMap()),null)
    if (document.text("kind") != "tiles") return blank()
    val fog = BattleFog.from(document,state) ?: return blank()
    val mask = FogGrid(fog)
    val dark = document.rows("areas").filter { it.flag("hidden") || it.flag("fog") }
    val hiddenTiles = dark.flatMap { it["tileIds"].arrayValue() }.toSet()
    val hiddenObjects = dark.flatMap { it["objectIds"].arrayValue() }.toSet()
    val tiles = document.tileViews(models)
    if (tiles.size != document.rows("tiles").size) return blank()
    for (tile in tiles) {
        if (tile.width !in 1..160 || tile.height !in 1..160 ||
            tile.x !in 0..fog.width-tile.width || tile.y !in 0..fog.height-tile.height) return blank()
        if (JsonPrimitive(tile.id) in hiddenTiles) mask.hide(tile)
    }
    val levels = Array(fog.width*fog.height) { mask.minimum(it%fog.width,it/fog.width) }
    val visible = tiles.filter { tile ->
        (tile.y until tile.y + tile.height).all { y ->
            (tile.x until tile.x + tile.width).all { x -> levels[y*fog.width+x] != Sight.Hidden }
        }
    }.mapTo(mutableSetOf()) { it.id }

    fun show(item: JsonObject): Boolean {
        val anchor = item["placement"].objectValue().text("tileId")
        val x = floor(item.decimal("x",-1f)).toInt()
        val y = floor(item.decimal("y",-1f)).toInt()
        return (anchor.isBlank() || anchor in visible) && x in 0 until fog.width && y in 0 until fog.height &&
            levels[y*fog.width+x]==Sight.Visible
    }
    val objects = state["objects"].objectValue()
    val projection = buildJsonObject {
        for (key in listOf("version", "kind", "width", "height", "grid")) document[key]?.let { put(key, it) }
        put("tiles", JsonArray(document.rows("tiles").filter { it.text("id") in visible }))
        val props = document.rows("objects").filter { it["id"] !in hiddenObjects && show(it) }
        put("objects", JsonArray(props.map {
            val override = objects[it.text("id")]
            if (override != null) JsonObject(it + ("open" to override)) else it
        }))
        val allowedObjects=props.mapTo(mutableSetOf()) { it.text("id") }
        val decals=document.rows("decals").filter { row ->
            val owner=row["anchor"].objectValue()
            when (owner.text("kind")) {
                "tile" -> owner.text("id") in visible
                "object" -> owner.text("id") in allowedObjects
                else -> false
            }
        }
        if (decals.isNotEmpty()) put("decals",JsonArray(decals))
        put("tokens", JsonArray(state.rows("tokens").filter { !it.flag("hidden") && !it.flag("physical") && show(it) }))
    }
    return PlayerMap(projection,mask.takeUnless { it.cleared })
}
