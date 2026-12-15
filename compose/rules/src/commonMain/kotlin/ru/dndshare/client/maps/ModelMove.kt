package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import kotlin.math.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

/** A translation of a model in the personal map editor. The original
 * document stays immutable until the whole placement is accepted. */
class ModelMove(
    private val source:JsonObject,private val models:Map<String,TileModel>,
    val group:String,val id:String,selected:ModelSelection=ModelSelection(),
) {
    private val width=source["width"].number()
    private val height=source["height"].number()
    private val tiles=source.tileViews(models)
    private val objects=source.rows("objects")
    private val byId=tiles.associateBy { it.id }
    private val attached:Set<String>
    private val moving:Set<String>
    private val levels:Map<String,Placement>
    private val occupants=mutableSetOf<Int>()
    private fun cellKey(tile:TileView,x:Int,y:Int)=(tile.level*height+y)*width+x
    val origin:GridCell
    val span:GridCell

    init {
        require(group in setOf("tiles","objects") && id.isNotBlank())
        require(width in 2..160 && height in 2..160 && width*height<=16000)
        require(tiles.size==source.rows("tiles").size && byId.size==tiles.size) { "Дождитесь загрузки каталога." }
        require(objects.size==source["objects"].arrayValue().size &&
            source.rows("lights").size==source["lights"].arrayValue().size)
        levels=tiles.placements()
        if (group=="tiles") {
            requireNotNull(byId[id])
            val selectedTiles=if (id in selected.tiles) selected.tiles else setOf(id)
            require(selectedTiles.all { it in byId }) { "Выделенная плитка больше недоступна." }
            val ids=tiles.dependentGroup(selectedTiles,levels)
            moving=ids
            attached=objects.filter { it["placement"].objectValue().text("tileId") in ids }
                .mapTo(mutableSetOf()) { it.text("id") }
            val selectedRoots=selectedTiles.map(byId::getValue)
            origin=GridCell(selectedRoots.minOf { it.x },selectedRoots.minOf { it.y })
            span=GridCell(selectedRoots.maxOf { it.x+it.width }-origin.x,selectedRoots.maxOf { it.y+it.height }-origin.y)
            for (tile in tiles) if (tile.id !in moving) {
                for (y in tile.y until tile.y+tile.height) for (x in tile.x until tile.x+tile.width)
                    occupants+=cellKey(tile,x,y)
            }
        } else {
            val row=objects.single { it.text("id")==id }
            val model=row.text("modelId")
            require(model.isEmpty() || models[model]?.tileType=="object")
            moving=emptySet()
            attached=setOf(id)
            origin=GridCell(floor(row.decimal("x")).toInt(),floor(row.decimal("y")).toInt())
            span=GridCell(1,1)
        }
    }

    private fun shiftedTile(tile:TileView,delta:GridCell):TileView {
        val next=tile.copy(x=tile.x+delta.x,y=tile.y+delta.y)
        require(next.x>=0 && next.y>=0 && next.x+tile.width<=width && next.y+tile.height<=height) {
            "Группа выходит за границы карты."
        }
        for (y in next.y until next.y+tile.height) for (x in next.x until next.x+tile.width)
            require(cellKey(next,x,y) !in occupants) { "Место на этом ярусе занято." }
        return next
    }

    private fun moveObject(row:JsonObject,delta:GridCell):JsonObject {
        val x=origin.x+delta.x
        val y=origin.y+delta.y
        require(x in 0 until width && y in 0 until height) { "Объект выходит за границы карты." }
        val anchor=row["placement"].objectValue()
        val level=byId[anchor.text("tileId")]?.level ?: 0
        val base=tiles.firstOrNull { it.level==level && it.covers(x,y) }
        val taken=objects.filter { it.text("id")!=id }.mapNotNull { item ->
            val p=item["placement"].objectValue()
            p["point"]?.number()?.takeIf { p.text("tileId")==base?.id }
        }.toSet()
        val index=base?.pointIndices(x,y)?.firstOrNull { it !in taken }
        val placement=if (index!=null) buildJsonObject { put("tileId",base.id);put("point",index) } else null
        require(index!=null || row.text("modelId").isBlank() && level==0) { "Нет свободной точки на этом ярусе." }
        val pt=if (index==null) null else base.surface(index,0f)
        return buildJsonObject {
            (row-"placement").forEach { (k,v) -> put(k,v) }
            if (placement!=null) put("placement",placement)
            put("x",pt?.x ?: x+.5f);put("y",pt?.y ?: y+.5f)
        }
    }

    /** Only recompute for a new cell. Return one history operation, keeping
     * unrelated fields, paint, local decals, area and camera references. */
    fun patch(delta:GridCell):SheetPatch? {
        if (delta==GridCell(0,0)) return null
        require(delta.x in -width..width && delta.y in -height..height)
        val changed=tiles.filter { it.id in moving }.associate { it.id to shiftedTile(it,delta) }
        val nextLevels=if (changed.isEmpty()) levels else tiles.map { changed[it.id] ?: it }.placements()
        val shifts=mutableMapOf<Pair<String,String>,Vertex>()
        for ((key,_) in changed) {
            shifts["tile" to key]=Vertex(delta.x.toFloat(),nextLevels.getValue(key).elevation-levels.getValue(key).elevation,
                delta.y.toFloat())
        }
        val fields=source.toMutableMap()
        if (changed.isNotEmpty()) fields["tiles"]=JsonArray(source.rows("tiles").map {
            val tile=changed[it.text("id")] ?: return@map it
            JsonObject(it+mapOf("x" to JsonPrimitive(tile.x),"y" to JsonPrimitive(tile.y)))
        })
        if (attached.isNotEmpty()) fields["objects"]=JsonArray(objects.map { row ->
            val key=row.text("id")
            if (key !in attached) return@map row
            val previous=row["placement"].objectValue()
            val oldTile=previous.text("tileId")
            val next=if (group=="objects") moveObject(row,delta) else {
                val tile=changed.getValue(oldTile)
                val point=tile.surface(previous["point"].number(-1),0f)
                JsonObject(row+mapOf("x" to JsonPrimitive(point.x),"y" to JsonPrimitive(point.y)))
            }
            val target=next["placement"].objectValue()
            fun elevation(tile:TileView?,point:JsonObject,layout:Map<String,Placement>):Float {
                if (tile==null || point.isEmpty()) return 0f
                return tile.surface(point["point"].number(-1),layout.getValue(tile.id).elevation).elevation
            }
            val newTile=target.text("tileId")
            val elevation=elevation(changed[newTile] ?: byId[newTile],target,nextLevels)-elevation(byId[oldTile],previous,levels)
            shifts["object" to key]=Vertex(next.decimal("x")-row.decimal("x"),elevation,next.decimal("y")-row.decimal("y"))
            next
        })
        if (source["lights"] is JsonArray) fields["lights"]=JsonArray(source.rows("lights").map { row ->
            val anchor=row["anchor"].objectValue()
            val shift=shifts[anchor.text("kind") to anchor.text("id")] ?: return@map row
            val x=row.decimal("x")+shift.x
            val y=row.decimal("y")+shift.z
            val elevation=row.decimal("elevation")+shift.y
            val margin=if(row.text("builtinKey").isBlank()) 0f else 128f
            require(x in -margin..width+margin && y in -margin..height+margin && elevation in 0f..512f) {
                "Привязанный источник света выходит за границы карты."
            }
            JsonObject(row+mapOf("x" to JsonPrimitive(x),"y" to JsonPrimitive(y),"elevation" to JsonPrimitive(elevation)))
        })
        return SheetPatch(path=sheetPath("document"),value=JsonObject(fields))
    }

    fun apply(draft:MapDraft,delta:GridCell):MapDraft {
        require(draft.document==source) { "Карта изменилась во время переноса." }
        return patch(delta)?.let { draft.change(it) } ?: draft
    }
}

/** Parallel rays have the same XZ displacement at every height. Preserve
 * the pointer's initial offset instead of jumping to the model's corner. */
fun MapCamera.gridDelta(x:Float,y:Float,dx:Float,dy:Float):GridCell? {
    if (side<=0 || x+dx !in 0f..<viewWidth || y+dy !in 0f..<viewHeight) return null
    val start=world(x,y,0f)
    val motion=world(x+dx,y+dy,0f)-start
    val axis=world(x,y,1f)-start
    if (abs(axis.y)<.00001f) return null
    val ground=motion-axis*(motion.y/axis.y)
    return GridCell(ground.x.roundToInt(),ground.z.roundToInt())
}
