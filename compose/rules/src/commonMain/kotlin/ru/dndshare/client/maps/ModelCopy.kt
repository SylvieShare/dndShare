package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import kotlin.math.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

data class CopiedGroup(val draft:MapDraft,val selection:ModelSelection)

/** A clipboard snapshot never contains a reference to a later revision.
 * Resolve occupied cells and placement points before recording a single edit. */
class ModelCopy(private val source:JsonObject,selected:ModelSelection,private val models:Map<String,TileModel>) {
    private val tiles=source.tileViews(models)
    private val originals=tiles.associateBy { it.id }
    private val objects=source.rows("objects")
    private val before=tiles.placements()
    private val chosen:ModelSelection
    val origin:GridCell
    val count get()=chosen.size

    init {
        selected.check(source)
        require(tiles.size==source.rows("tiles").size) { "Дождитесь загрузки каталога." }
        val attached=objects.filter { it["placement"].objectValue().text("tileId") in selected.tiles }
        chosen=ModelSelection(selected.tiles,selected.objects+attached.map { it.text("id") }).visible(source)
        val members=tiles.filter { it.id in chosen.tiles }.map { GridCell(it.x,it.y) }+
            objects.filter { it.text("id") in chosen.objects }.map {
                GridCell(floor(it.decimal("x")).toInt(),floor(it.decimal("y")).toInt())
            }
        origin=GridCell(members.minOf { it.x },members.minOf { it.y })
    }

    fun paste(draft:MapDraft,at:GridCell):CopiedGroup {
        require(source==draft.document) { "Содержимое карты изменилось. Скопируйте группу повторно." }
        val width=source["width"].number()
        val height=source["height"].number()
        require(at.x in 0 until width && at.y in 0 until height)
        require(tiles.size+chosen.tiles.size<=4096 && objects.size+chosen.objects.size<=1000) {
            "Группа не помещается в лимит карты."
        }
        val dx=at.x-origin.x
        val dy=at.y-origin.y
        val ids=chosen.tiles.associateWith { Uuid.random().toString() }
        val props=chosen.objects.associateWith { Uuid.random().toString() }
        val all=source.toMutableMap()
        val occupied=mutableSetOf<Int>()
        fun occupy(tile:TileView) {
            require(tile.x>=0 && tile.y>=0 && tile.x+tile.width<=width && tile.y+tile.height<=height) {
                "Группа выходит за границы карты."
            }
            for (y in tile.y until tile.y+tile.height) for (x in tile.x until tile.x+tile.width)
                require(occupied.add((tile.level*height+y)*width+x)) { "Место на этом ярусе занято." }
        }
        tiles.forEach(::occupy)
        val group=tiles.filter { it.id in ids }
        val floor=group.minOfOrNull { it.level } ?: 0
        val changed=group.associate { old ->
            require(!old.model.hidden) { "Модель недоступна для копирования." }
            old.id to old.copy(id=ids.getValue(old.id),x=old.x+dx,y=old.y+dy,level=old.level-floor).also(::occupy)
        }
        val result=tiles+changed.values
        val after=result.placements()
        val shifts=mutableMapOf<Pair<String,String>,Vertex>()
        val added=source.rows("tiles").mapNotNull { row ->
            val key=row.text("id")
            val tile=changed[key] ?: return@mapNotNull null
            shifts["tile" to key]=Vertex(dx.toFloat(),after.getValue(tile.id).elevation-before.getValue(key).elevation,
                dy.toFloat())
            JsonObject(row+mapOf("id" to JsonPrimitive(tile.id),"x" to JsonPrimitive(tile.x),
                "y" to JsonPrimitive(tile.y),"level" to JsonPrimitive(tile.level)))
        }
        if (added.isNotEmpty()) all["tiles"]=JsonArray(source.rows("tiles")+added)
        val taken=mutableSetOf<Pair<String,Int>>()
        // Reserve both old and remapped slots before fitting loose objects.
        for (row in objects) {
            val p=row["placement"].objectValue()
            val old=p.text("tileId")
            if (old.isBlank()) continue
            val point=p["point"].number(-1)
            taken+=old to point
            if (row.text("id") in props) ids[old]?.let { taken+=it to point }
        }
        val copies=objects.mapNotNull { row ->
            val key=row.text("id")
            val nextId=props[key] ?: return@mapNotNull null
            val model=row.text("modelId")
            if (model.isNotBlank()) require(models[model]?.let { it.tileType=="object" && !it.hidden }==true) {
                "Модель предмета недоступна для копирования."
            }
            val old=row["placement"].objectValue()
            val parent=old.text("tileId")
            val elevation=if (parent.isBlank()) 0f else originals.getValue(parent)
                .surface(old["point"].number(-1),before.getValue(parent).elevation).elevation
            val x=row.decimal("x")+dx
            val y=row.decimal("y")+dy
            require(x in 0f..<width.toFloat() && y in 0f..<height.toFloat()) { "Предмет выходит за границы карты." }
            val cell=GridCell(x.toInt(),y.toInt())
            val base=changed[parent] ?: if (parent.isBlank() && model.isBlank()) null else
                result.filter { it.covers(cell.x,cell.y) && it.model.canStand }.maxByOrNull { it.level }
            val index=if (parent in ids) old["point"].number(-1) else
                base?.pointIndices(cell.x,cell.y)?.firstOrNull { (base.id to it) !in taken }
            require(index!=null || model.isBlank() && parent.isBlank()) { "Нет свободной точки для предмета." }
            val point=if (index==null || base==null) null else {
                taken+=base.id to index
                base.surface(index,after.getValue(base.id).elevation)
            }
            val px=point?.x ?: x
            val py=point?.y ?: y
            shifts["object" to key]=Vertex(px-row.decimal("x"),(point?.elevation ?: 0f)-elevation,py-row.decimal("y"))
            buildJsonObject {
                for ((name,value) in row) if (name!="placement") put(name,value)
                put("id",nextId);put("x",px);put("y",py)
                if (base!=null && index!=null) put("placement",JsonObject(old+mapOf(
                    "tileId" to JsonPrimitive(base.id),"point" to JsonPrimitive(index))))
            }
        }
        if (copies.isNotEmpty()) all["objects"]=JsonArray(objects+copies)
        for (collection in listOf("lights","decals")) {
            val original=source.rows(collection)
            val attached=original.mapNotNull { row ->
                if (collection=="lights" && row.text("builtinKey").isBlank()) return@mapNotNull null
                val anchor=row["anchor"].objectValue()
                val kind=anchor.text("kind")
                val old=anchor.text("id")
                val shift=shifts[kind to old] ?: return@mapNotNull null
                val nextId=if (kind=="tile") ids.getValue(old) else props.getValue(old)
                buildJsonObject {
                    for ((name,value) in row) put(name,value)
                    put("id",Uuid.random().toString())
                    put("anchor",JsonObject(anchor+("id" to JsonPrimitive(nextId))))
                    if (collection=="lights") {
                        val h=row.decimal("elevation")+shift.y
                        require(h in 0f..512f) { "Встроенный свет выходит за границы сцены." }
                        put("x",row.decimal("x")+shift.x);put("y",row.decimal("y")+shift.z);put("elevation",h)
                    }
                }
            }
            if (attached.isNotEmpty()) {
                require(collection!="decals" || original.size+attached.size<=512) { "На карте не может быть больше 512 декалей." }
                all[collection]=JsonArray(original+attached)
            }
        }
        val modified=draft.change(SheetPatch(path=sheetPath("document"),value=JsonObject(all)))
        return CopiedGroup(modified,ModelSelection(ids.values.toSet(),props.values.toSet()))
    }
}
