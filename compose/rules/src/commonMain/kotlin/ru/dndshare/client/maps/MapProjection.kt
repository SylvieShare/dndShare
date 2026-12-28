package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import kotlin.math.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

/** Coordinates in eighths of a cell. No tile, model, layer or private metadata. */
data class GroundRun(val start: Int,val end: Int,val row: Int,val explored: Boolean,val bottom:Int=row+1)
data class PlayerMap(val scene: JsonObject,val mask: FogGrid?,val ground: List<GroundRun> = emptyList())

/** Partially exposed large tiles supply an anonymous footprint only. A complete
 * tile on any level takes precedence. Work is bounded by the map grid. */
private fun revealedGround(tiles: List<TileView>,visible: Set<String>,mask: FogGrid): List<GroundRun> {
    if (tiles.none { it.id !in visible && it.width*it.height>1 }) return emptyList()
    val width = mask.width/8
    val cells = BooleanArray(width*(mask.height/8))
    // Fill hidden footprints first, then subtract all resolved ones.
    for (resolved in listOf(false,true)) for (tile in tiles) {
        if ((tile.id in visible)!=resolved || !resolved && tile.width*tile.height==1) continue
        for (row in tile.y until tile.y+tile.height) {
            val from = row*width+tile.x
            cells.fill(!resolved,from,from+tile.width)
        }
    }
    val result = mutableListOf<GroundRun>()
    val previous = IntArray(mask.width) { -1 }
    mask.runs { start,end,y,level ->
        if (level!=Sight.Hidden && result.size<=16000) {
            var x = start
            val offset = y/8*width
            while (x<end) {
                val inside = cells[offset+x/8]
                val first = x
                do { x = min(end,(x/8+1)*8) }
                while (x<end && cells[offset+x/8]==inside)
                if (inside) {
                    val last = previous[first]
                    val prior = result.getOrNull(last)
                    val dim = level==Sight.Explored
                    if (prior!=null && prior.bottom==y && prior.end==x && prior.explored==dim) {
                        result[last] = prior.copy(bottom=y+1)
                    } else {
                        previous[first] = result.size
                        result.add(GroundRun(first,x,y,dim))
                    }
                }
            }
        }
    }
    // A pathological checkerboard of tiny reveals must not stall drawing.
    return if (result.size>16000) emptyList() else result
}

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
    val identities = mutableSetOf<String>()
    for (tile in tiles) {
        if (tile.id.isBlank() || !identities.add(tile.id)) return blank()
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
    return PlayerMap(projection,mask.takeUnless { it.cleared },revealedGround(tiles,visible,mask))
}

/** The public model endpoint selects definitions by placement IDs and visible creature types.
 * Moving a token or the camera alone does not invalidate the catalogue. */
data class TableModelScope(val models:Set<String>,val creatures:Set<CreatureModelKey>)
data class CreatureModelKey(val item:Long,val base:String,val size:Float)

fun tableModelScope(document:JsonObject,state:JsonObject):TableModelScope {
    val models=buildSet {
        for (field in listOf("tiles","objects")) for (row in document.rows(field)) {
            row.text("modelId").takeIf(String::isNotBlank)?.let { add(it) }
        }
    }
    val bases=state.flag("useCreatureBases")
    val creatures=buildSet {
        for (token in state.rows("tokens")) {
            if (token.text("kind")!="creature" || token.flag("dead") || token.flag("hidden") || token.flag("physical")) continue
            val item=token["itemId"].referenceId() ?: continue
            val base=if (bases) token.text("baseModelId") else ""
            add(CreatureModelKey(item,base,if (base.isBlank()) 0f else token.decimal("size")))
        }
    }
    return TableModelScope(models,creatures)
}

/** Stored thumbnails are shared with catalogue visitors. Exclude masked owners
 * and their attachments before scheduling any geometry or texture requests. */
fun snapshotDocument(document:JsonObject):JsonObject {
    val areas=document.rows("areas").filter { it.flag("hidden") || it.flag("fog") }
    val dark=areas.map { it.text("id") }.toSet()
    val tiles=areas.flatMap { it["tileIds"].arrayValue() }.toSet()
    val objects=areas.flatMap { it["objectIds"].arrayValue() }.toMutableSet()
    for (row in document.rows("objects")) {
        if (row["placement"].objectValue()["tileId"] in tiles) row["id"]?.let(objects::add)
    }
    return JsonObject(document+buildJsonObject {
        put("tiles",JsonArray(document.rows("tiles").filterNot { it["id"] in tiles }))
        put("objects",JsonArray(document.rows("objects").filterNot { it["id"] in objects }))
        put("lights",JsonArray(document.rows("lights").filterNot { it.text("areaId") in dark }))
        put("decals",JsonArray(document.rows("decals").filter { decal ->
            val owner=decal["anchor"].objectValue()
            when (owner.text("kind")) {
                "tile" -> owner["id"] !in tiles
                "object" -> owner["id"] !in objects
                else -> false
            }
        }))
        put("tokens",JsonArray(emptyList()))
    })
}
