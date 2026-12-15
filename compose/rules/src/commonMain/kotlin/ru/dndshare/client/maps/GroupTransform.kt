package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import kotlin.math.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

/** A sequence of 90 degree turns keeps its first pivot. Recomputing it
 * after rounding would move mixed even/odd footprints across the board. */
class GroupTransform {
    private var last:List<TileView> = emptyList()
    private var pivot=GridCell(0,0)

    // Use doubled coordinates to represent both grid vertices and cell centres.
    private fun center(group:List<TileView>):GridCell {
        val x=group.minOf { it.x }+group.maxOf { it.x+it.width }
        val y=group.minOf { it.y }+group.maxOf { it.y+it.height }
        if (x%2==y%2) return GridCell(x,y)
        return GridCell(x+x%2,y+y%2)
    }

    fun apply(draft:MapDraft,selected:ModelSelection,models:Map<String,TileModel>,mirror:Boolean):MapDraft {
        val doc=draft.document
        selected.check(doc)
        require(!mirror || selected.tiles.isNotEmpty())
        val tiles=doc.tileViews(models)
        require(tiles.size==doc.rows("tiles").size) { "Дождитесь загрузки каталога." }
        val before=tiles.placements()
        val ids=tiles.dependentGroup(selected.tiles,before)
        selected.includingDependents(doc,ids)
        val group=tiles.filter { it.id in ids }
        val origin=when {
            group.isEmpty() -> GridCell(0,0)
            last==group && !mirror -> pivot
            else -> center(group)
        }
        val axis=if (group.isEmpty()) 0 else group.minOf { it.x }+group.maxOf { it.x+it.width }
        val changed=group.associate { tile ->
            tile.id to when {
                mirror -> tile.copy(x=axis-tile.x-tile.width,
                    rotation=(360-tile.rotation)%360,mirrored=!tile.mirrored)
                group.size==1 -> tile.copy(rotation=(tile.rotation+90)%360)
                else -> tile.copy(x=(origin.x+origin.y)/2-tile.y-tile.height,
                    y=(origin.y-origin.x)/2+tile.x,rotation=(tile.rotation+90)%360)
            }
        }
        val next=tiles.map { changed[it.id] ?: it }
        val width=doc["width"].number()
        val height=doc["height"].number()
        val occupied=mutableSetOf<Int>()
        for (tile in next) {
            require(tile.x>=0 && tile.y>=0 && tile.x+tile.width<=width && tile.y+tile.height<=height) {
                "Группа выходит за границы карты."
            }
            for (y in tile.y until tile.y+tile.height) for (x in tile.x until tile.x+tile.width)
                require(occupied.add((tile.level*height+y)*width+x)) { "Место на этом ярусе занято." }
        }
        val after=next.placements()
        val result=doc.toMutableMap()
        val frames=mutableMapOf<Pair<String,String>,AnchorChange>()
        if (group.isNotEmpty()) {
            val previous=group.associateBy { it.id }
            result["tiles"]=JsonArray(doc.rows("tiles").map { row ->
                val key=row.text("id")
                val tile=changed[key] ?: return@map row
                val old=previous.getValue(key)
                frames["tile" to key]=AnchorChange(old.x+old.width/2f,old.y+old.height/2f,
                    tile.x+tile.width/2f,tile.y+tile.height/2f,
                    after.getValue(key).elevation-before.getValue(key).elevation,mirror,!mirror)
                buildJsonObject {
                    for ((k,v) in row) if (k!="mirrored") put(k,v)
                    put("x",tile.x);put("y",tile.y);put("rotation",tile.rotation)
                    if (tile.mirrored) put("mirrored",true)
                }
            })
        }
        if ("objects" in doc) result["objects"]=JsonArray(doc.rows("objects").map { row ->
            val owner=row["placement"].objectValue()
            val tileId=owner.text("tileId")
            val tile=changed[tileId]
            val id=row.text("id")
            if (tile==null && (mirror || id !in selected.objects)) return@map row
            val point=tile?.surface(owner["point"].number(-1),0f)
            val x=row.decimal("x")
            val y=row.decimal("y")
            frames["object" to id]=AnchorChange(x,y,point?.x ?: x,point?.y ?: y,
                if(tile!=null) after.getValue(tileId).elevation-before.getValue(tileId).elevation else 0f,false,!mirror)
            buildJsonObject {
                for ((k,v) in row) put(k,v)
                if (point!=null) { put("x",point.x);put("y",point.y) }
                if (!mirror) put("rotation",(row["rotation"].number()+90)%360)
            }
        })
        if ("lights" in doc) result["lights"]=JsonArray(doc.rows("lights").map { light ->
            val a=light["anchor"].objectValue()
            val change=frames[a.text("kind") to a.text("id")] ?: return@map light
            change.light(light,width,height)
        })
        val updated=draft.change(SheetPatch(path=sheetPath("document"),value=JsonObject(result)))
        last=if (mirror) emptyList() else changed.values.toList()
        pivot=origin
        return updated
    }
}

private data class AnchorChange(
    val oldX:Float,val oldY:Float,val x:Float,val y:Float,val dz:Float,
    val reflect:Boolean,val turn:Boolean,
) {
    fun light(row:JsonObject,width:Int,height:Int):JsonObject {
        val horizontal=row.decimal("x")-oldX
        val vertical=row.decimal("y")-oldY
        val newX=x+when { reflect -> -horizontal;turn -> -vertical;else -> horizontal }
        val newY=y+if (turn) horizontal else vertical
        val elevation=row.decimal("elevation")+dz
        val margin=if(row.text("builtinKey").isBlank()) 0f else 128f
        require(newX in -margin..width+margin && newY in -margin..height+margin && elevation in 0f..512f) {
            "Привязанный источник света выходит за границы карты."
        }
        return JsonObject(row+mapOf("x" to JsonPrimitive(newX),"y" to JsonPrimitive(newY),
            "elevation" to JsonPrimitive(elevation)))
    }
}
