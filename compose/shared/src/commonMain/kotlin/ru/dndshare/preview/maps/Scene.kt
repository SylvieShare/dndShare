package ru.dndshare.preview.maps

import androidx.compose.ui.graphics.*
import kotlinx.serialization.json.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import kotlin.math.*

internal data class Piece(
    val key: String, val id: String, val x: Float, val y: Float, val base: Float, val top: Float,
    val width: Float, val height: Float, val color: Color, val mesh: List<Face>? = null, val frame:OwnerFrame? = null,
) {
    val anchor get() = DecalAnchor(if(key=="tiles") "tile" else "object",id)
    val normals by lazy { mesh.orEmpty().map { face-> (face.b-face.a).cross(face.c-face.a).unit() } }
    val centerX get() = x + width / 2
    val centerY get() = y + height / 2
}

internal data class Scene(
    val pieces: List<Piece>, val lamps: List<JsonObject>, val sun: Vertex, val lighting: Boolean,
    val markers: List<JsonObject>, val approximate: Boolean,
) {
    // Camera-only updates reuse object tints and the five face colours of fallback boxes.
    val tints by lazy { pieces.map { lit(it) } }
    val boxColors by lazy {
        val palette=mutableMapOf<Color,BoxColors>()
        pieces.mapIndexed { index,piece ->
            if (piece.mesh!=null) null else palette.getOrPut(tints[index]) { BoxColors(tints[index]) }
        }
    }

    // Camera motion and shadow passes do not invalidate tangent-space lighting.
    // Only pieces with decoded relief allocate a secondary paint table.
    val litFaces by lazy {
        pieces.map { piece ->
            val mesh=piece.mesh
            if (mesh==null || mesh.none { it.paint?.normals?.image!=null }) null
            else mesh.mapIndexed { i,face ->
                val paint=face.paint
                val sampled=paint?.normals?.light(face,piece.normals[i],sun)
                if (paint!=null && sampled!=null) paint.copy(light=sampled) else paint
            }
        }
    }
}

internal fun JsonObject.tint(default: Int = 0x9c87de) =
    Color((text("color").removePrefix("#").takeIf { it.length == 6 }?.toIntOrNull(16) ?: default) or 0xff000000.toInt())

internal fun makeScene(
    doc: JsonObject, catalogue: Map<String, TileModel>, meshes: Map<String, Mesh>, threeD: Boolean, area: String?,
): Scene {
    val tiles = doc.tileViews(catalogue)
    val byId = tiles.associateBy { it.id }
    val supports = runCatching { tiles.placements() }.getOrNull().orEmpty()
    val light = doc.flag("lightingEnabled")
    val sun = doc["sun"].objectValue()
    val angle = sun.decimal("angle",225f) * PI.toFloat() / 180f
    val slope = sun.decimal("elevation",45f) * PI.toFloat() / 180f
    val direction = if (!light) defaultSunDirection else if (!sun.flag("enabled")) Vertex(0f,0f,0f)
        else Vertex(sin(angle)*cos(slope), sin(slope), cos(angle)*cos(slope))
    val group = doc.rows("areas").firstOrNull { it.text("id") == area }
    val members = group?.get("tileIds").arrayValue().toSet()
    val objects = group?.get("objectIds").arrayValue().toSet()
    val selected = group?.tint() ?: Color.Unspecified
    val pieces = mutableListOf<Piece>()
    var budget = 56000
    val instances = tiles.size+doc.rows("objects").size
    val perPiece = (budget/maxOf(1,instances)).coerceIn(48,4600)
    val detail = mutableMapOf<String,Mesh>()
    val geometry=mutableMapOf<String,String>()
    fun key(model:TileModel)=geometry.getOrPut(model.id) { model.geometrySources().firstOrNull().orEmpty() }
        .takeIf(String::isNotEmpty)
    var approximate = false
    fun faces(key: String?, mirrored: Boolean, project: (Vertex) -> Vertex): List<Face>? {
        if (!threeD) return null
        val mesh = key?.let { name ->
            meshes[name]?.let { source ->
                detail.getOrPut(name) { if (instances > 30) source.simplify(perPiece) else source }
            }
        }
        if (mesh == null || mesh.faces.size > budget) {
            approximate = true
            return null
        }
        if (mesh.approximate) approximate = true
        budget -= mesh.faces.size
        val matrix=NormalMatrix.from(project)
        return mesh.faces.map {
            val paint=it.paint?.placed(matrix,mirrored)
            if (mirrored) Face(project(it.a), project(it.c), project(it.b), it.rgb,paint)
            else Face(project(it.a), project(it.b), project(it.c), it.rgb,paint)
        }
    }
    for (tile in tiles.sortedBy { it.level }) {
        val model = tile.model
        val base = supports[tile.id]?.elevation ?: tile.level.toFloat()
        val color = when {
            JsonPrimitive(tile.id) in members -> selected
            model.tileType.startsWith("wall") -> Color(0xff998677)
            model.tileType == "stairs" -> Color(0xffaf956f)
            else -> lerp(Color(0xff595568), Color(0xff8d84a9), ((model.id.hashCode() and 15) / 18f))
        }
        val frame = OwnerFrame { v ->
            val w = tile.transform(v.x + (model.placementOffset?.getOrNull(0) ?: 0f) + model.width / 2f,
                v.z + (model.placementOffset?.getOrNull(1) ?: 0f) + model.height / 2f, v.y + base - model.mountDepth)
            Vertex(w.x, w.elevation, w.y)
        }
        val tileFaces = faces(key(model),tile.mirrored,frame::world)
        val height = max(.13f, max(model.surfaceHeight, model.maxHeight) - model.mountDepth)
        pieces += Piece("tiles", tile.id, tile.x.toFloat(), tile.y.toFloat(), base, base + height,
            tile.width.toFloat(), tile.height.toFloat(), color, tileFaces,frame)
    }
    // Only unanchored props need a ground lookup. Tiles have integral cell bounds.
    val elevations by lazy {
        val width=doc["width"].number().coerceIn(1,160)
        val height=doc["height"].number().coerceIn(1,160)
        val levels=FloatArray(width*height) { Float.NEGATIVE_INFINITY }
        for (piece in pieces) if (piece.key=="tiles") {
            for (row in piece.y.toInt().coerceAtLeast(0) until min(height,(piece.y+piece.height).toInt()))
                for (col in piece.x.toInt().coerceAtLeast(0) until min(width,(piece.x+piece.width).toInt())) {
                    val cell=row*width+col
                    levels[cell]=max(levels[cell],piece.top)
                }
        }
        fun ground(x:Float,y:Float):Float {
            if (x<0f || y<0f || x>=width || y>=height) return 0f
            return levels[y.toInt()*width+x.toInt()].takeIf { it.isFinite() } ?: 0f
        }
        ::ground
    }
    for (item in doc.rows("objects")) {
        val x = item.decimal("x")
        val y = item.decimal("y")
        val anchor = item["placement"].objectValue()
        val tile = byId[anchor.text("tileId")]
        val base = if (tile != null) {
            val level = supports[tile.id]?.elevation ?: 0f
            runCatching { tile.surface(anchor["point"].number(), level).elevation }.getOrDefault(level)
        } else {
            elevations(x,y)
        }
        val scale = item.decimal("scale", 1f).coerceIn(.25f, 8f)
        val a = item.decimal("rotation") * PI.toFloat() / 180
        val c = cos(a)
        val s = sin(a)
        val model = catalogue[item.text("modelId")]
        val frame = OwnerFrame { v ->
            Vertex(x + (v.x*c - v.z*s)*scale, base + v.y*scale, y + (v.x*s + v.z*c)*scale)
        }
        val objFaces = faces(item.propKey() ?: model?.let(::key), false,frame::world)
        val color = if (item["id"] in objects) selected else if (item.flag("open")) Color(0xffffd590) else Color(0xffe6b07f)
        val side = .6f * scale
        pieces += Piece("objects", item.text("id"), x - side / 2, y - side / 2, base,
            base + (model?.maxHeight?.coerceAtLeast(.3f) ?: .65f) * scale, side, side, color, objFaces,if(model!=null)frame else null)
    }
    return Scene(pieces, doc.rows("lights").filter { it.flag("enabled") }.take(128), direction, light,
        doc.rows("tokens"), approximate)
}
