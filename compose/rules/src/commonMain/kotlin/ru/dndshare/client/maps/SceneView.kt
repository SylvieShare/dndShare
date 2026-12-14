package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import kotlin.math.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

/** World-space Y is elevation. The wire order is [column, row, elevation]. */
internal operator fun Vertex.plus(v: Vertex) = Vertex(x+v.x,y+v.y,z+v.z)
internal operator fun Vertex.times(a: Float) = Vertex(x*a,y*a,z*a)
private fun Vertex.vector() = buildJsonArray { add(x);add(z);add(y) }
private fun Vertex.bounded(bound: Float) = x in -bound..bound && y in -bound..bound && z in -bound..bound

data class SceneView(
    val position: Vertex, val target: Vertex, val up: Vertex, val width: Float, val aspect: Float,
) {
    init {
        require(position.bounded(2000f) && target.bounded(2000f) && up.bounded(1f))
        val delta = position-target
        val cross = delta.cross(up)
        require(delta.dot(delta)>.0001f && up.dot(up)>.01f && cross.dot(cross)>.000001f)
        require(width in .25f..2000f && aspect in .25f..4f)
    }
    val eye = (position-target).unit()
    val right = up.cross(eye).unit()
    val down = right.cross(eye).unit()

    fun json() = buildJsonObject {
        put("position",position.vector()); put("target",target.vector()); put("up",up.vector())
        put("width",width); put("aspect",aspect)
    }

    fun display(sceneId: String? = null) = buildJsonObject {
        require(sceneId == null || sceneId.matches(Regex("[A-Za-z0-9_-]{1,80}")))
        if (sceneId != null) put("sceneId",sceneId)
        put("view",json())
        put("x",target.x.coerceIn(-160f,320f));put("y",target.z.coerceIn(-160f,320f))
        put("cellPixels",(1000f/width).coerceIn(8f,400f));put("rotation",0)
    }

    companion object {
        fun read(data: JsonElement?): SceneView? {
            val obj = data as? JsonObject ?: return null
            fun point(field: String): Vertex {
                val v = obj[field].arrayValue()
                require(v.size==3)
                return Vertex(v[0].jsonPrimitive.float,v[2].jsonPrimitive.float,v[1].jsonPrimitive.float)
            }
            return runCatching { SceneView(point("position"),point("target"),point("up"),
                obj.decimal("width"),obj.decimal("aspect")) }.getOrNull()
        }
    }
}

fun JsonObject.saveCamera(label: String,view: SceneView,replacing: String? = null): SheetPatch {
    val existing = rows("cameras")
    require(text("kind")=="tiles" && label.trim().length in 1..100)
    require(if (replacing==null) existing.size<64 else existing.any { it.text("id")==replacing })
    val id = replacing ?: Uuid.random().toString()
    val camera = buildJsonObject { put("id",id);put("name",label.trim());put("view",view.json()) }
    val result = if (replacing==null) existing + listOf(camera) else existing.map {
        if (it.text("id")==id) JsonObject(it+camera) else it
    }
    return SheetPatch(path=sheetPath("document","cameras"),value=JsonArray(result))
}

fun JsonObject.deleteCamera(id: String): SheetPatch {
    val existing = rows("cameras")
    require(text("kind")=="tiles" && existing.any { it.text("id")==id })
    if (existing.size==1) return SheetPatch("remove",sheetPath("document","cameras"))
    return SheetPatch(path=sheetPath("document","cameras"),value=JsonArray(existing.filterNot { it.text("id")==id }))
}
