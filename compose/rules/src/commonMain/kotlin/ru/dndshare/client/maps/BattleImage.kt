package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import kotlin.math.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

data class BattleImage(val url: String, val pixelsWide: Int, val pixelsHigh: Int, val cellPixels: Float,
                       val offsetX: Float, val offsetY: Float) {
    companion object {
        fun height(width: Int, pixelsWide: Int, pixelsHigh: Int): Int {
            require(width in 2..160 && pixelsWide in width..16384 && pixelsHigh in 1..16384 &&
                pixelsWide * pixelsHigh <= 64000000 && pixelsWide <= 4096 * width) { "Проверьте размер изображения и число клеток." }
            val height = maxOf(2, (pixelsHigh * width + pixelsWide - 1) / pixelsWide)
            require(height <= 160 && width * height <= 16000) { "Уменьшите число клеток по ширине." }
            return height
        }

        fun from(map: JsonObject, session: String, public: Boolean): BattleImage? {
            val doc = map["document"].objectValue()
            val id = map.text("id")
            val valid = Regex("[a-zA-Z0-9_-]{1,128}")
            if (doc.text("kind") != "image" || !id.matches(valid) || !session.matches(valid)) return null
            val data = doc["image"].objectValue()
            val base = if (public) "/api/public/sessions/" else "/api/sessions/"
            val url = base + session + "/map-images/" + id
            if (data.text("url") != url) return null
            val w = data["pixelWidth"].number()
            val h = data["pixelHeight"].number()
            val size = data.decimal("cellPixels")
            val x = data.decimal("offsetX")
            val y = data.decimal("offsetY")
            if (data.text("id").toLongOrNull()?.let { it > 0 } != true || w !in 1..16384 || h !in 1..16384 ||
                w*h > 64000000 || size !in 1f..4096f || x !in -160f..160f || y !in -160f..160f) return null
            return BattleImage(url,w,h,size,x,y)
        }
    }
}

fun TacticalMap.alignImage(size: Float,x: Float,y: Float): SheetPatch {
    require(document.text("kind") == "image" && size in 1f..4096f && x in -160f..160f && y in -160f..160f)
    val image = document.getValue("image").jsonObject
    val current = JsonObject(image + mapOf("cellPixels" to JsonPrimitive(size),
        "offsetX" to JsonPrimitive(x),"offsetY" to JsonPrimitive(y)))
    return SheetPatch(path = sheetPath("document","image"),value = current)
}

fun TacticalMap.zone(name: String,a: GridCell,b: GridCell,visibility: String): List<SheetPatch> {
    require(visibility in setOf("hidden","visible","explored"))
    require(name.trim().length in 1..100 && document.rows("zones").size < 200)
    for (cell in listOf(a,b)) require(cell.x in 0 until document["width"].number() && cell.y in 0 until document["height"].number())
    val id = Uuid.random().toString()
    val region = buildJsonObject {
        put("id",id);put("name",name.trim());put("cells",JsonArray(emptyList()))
        put("rects",buildJsonArray { add(buildJsonObject {
            put("x",minOf(a.x,b.x));put("y",minOf(a.y,b.y))
            put("width",abs(a.x-b.x)+1);put("height",abs(a.y-b.y)+1)
        }) })
    }
    val path = sheetPath("document","zones") + sheetSelector("id",JsonPrimitive(id))
    return listOf(SheetPatch("insert",path,region),
        SheetPatch(path=sheetPath("state","zones"),value=JsonObject(zones + (id to JsonPrimitive(visibility)))))
}

fun TacticalMap.removeZone(id: String): List<SheetPatch> {
    require(document.rows("zones").any { it.text("id")==id })
    val path = sheetPath("document","zones") + sheetSelector("id",JsonPrimitive(id))
    return listOf(SheetPatch("remove",path),
        SheetPatch(path=sheetPath("state","zones"),value=JsonObject(zones-id)))
}

/** Same priorities as the Vue map. A missing visibility state never reveals a public image. */
enum class Sight {
    Hidden, Explored, Visible;
    companion object {
        fun parse(key: String) = when(key) {
            "visible" -> Visible
            "explored" -> Explored
            else -> Hidden
        }
    }
}

data class FogRect(val x: Float,val y: Float,val w: Float,val h: Float,val sight: Sight)
class BattleFog private constructor(
    val width: Int, val height: Int, val default: Sight, val rectangles: List<FogRect>,
) {
    fun sight(x: Float,y: Float): Sight {
        if (x < 0 || y < 0 || x >= width || y >= height) return Sight.Hidden
        return rectangles.lastOrNull { x >= it.x && y >= it.y && x < it.x+it.w && y < it.y+it.h }?.sight ?: default
    }
    val hasContent get() = default != Sight.Hidden || rectangles.any { it.sight != Sight.Hidden }

    companion object {
        fun from(document: JsonObject,state: JsonObject): BattleFog? {
            val w = document["width"].number()
            val h = document["height"].number()
            if (w !in 2..160 || h !in 2..160 || w*h>16000) return null
            val fog = (state["fog"] as? JsonPrimitive)?.booleanOrNull ?: return null
            if (!fog) return BattleFog(w,h,Sight.Visible,emptyList())
            val base = Sight.parse(state.text("defaultVisibility"))
            val values = state["zones"].objectValue()
            val regions = mutableListOf<FogRect>()
            for (zone in document.rows("zones").sortedBy { Sight.parse(values.text(it.text("id"))) }) {
                val level = Sight.parse(values.text(zone.text("id")))
                for (cell in zone["cells"].arrayValue()) {
                    val n = cell.number(-1)
                    if (n !in 0 until w*h) return null
                    regions.add(FogRect((n%w).toFloat(),(n/w).toFloat(),1f,1f,level))
                }
                for (rect in zone.rows("rects")) {
                    val x = rect.decimal("x",Float.NaN)
                    val y = rect.decimal("y",Float.NaN)
                    val dx = rect.decimal("width")
                    val dy = rect.decimal("height")
                    if (x !in 0f..w.toFloat() || y !in 0f..h.toFloat() || dx !in .01f..w-x+.001f || dy !in .01f..h-y+.001f) return null
                    regions.add(FogRect(x,y,dx,dy,level))
                }
            }
            return BattleFog(w,h,base,regions)
        }
    }
}
