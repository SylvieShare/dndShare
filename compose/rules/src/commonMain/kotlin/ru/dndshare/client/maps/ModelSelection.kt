package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

const val DEFAULT_AREA_COLOR="#8b5cf6"

/** IDs remain scoped to their collection. Selection itself is a view state
 * and must never be written to a map or shared with a player display. */
data class ModelSelection(val tiles:Set<String> = emptySet(),val objects:Set<String> = emptySet()) {
    val size get()=tiles.size+objects.size
    fun includes(key:String,id:String)=when(key) {
        "tiles" -> id in tiles
        "objects" -> id in objects
        else -> false
    }
    fun toggle(key:String,id:String):ModelSelection {
        require(id.isNotBlank())
        fun Set<String>.flip()=if (id in this) this-id else this+id
        return when(key) {
            "tiles" -> copy(tiles=tiles.flip())
            "objects" -> copy(objects=objects.flip())
            else -> this
        }
    }
    fun owns(row:JsonObject):Boolean {
        val anchor=row["anchor"].objectValue()
        return includes(anchor.text("kind")+"s",anchor.text("id"))
    }
    fun visible(doc:JsonObject):ModelSelection {
        if (size==0) return this
        val hidden=doc.rows("areas").filter { it.flag("hidden") }
        val omitTiles=hidden.flatMap { it["tileIds"].arrayValue() }.toSet()
        val omitObjects=hidden.flatMap { it["objectIds"].arrayValue() }.toSet()
        return ModelSelection(doc.rows("tiles").filter { it["id"] !in omitTiles && it.text("id") in tiles }
            .mapTo(linkedSetOf()) { it.text("id") },
            doc.rows("objects").filter { it["id"] !in omitObjects && it.text("id") in objects &&
                it["placement"].objectValue()["tileId"] !in omitTiles }.mapTo(linkedSetOf()) { it.text("id") })
    }
    internal fun check(doc:JsonObject) {
        require(size>0 && this==visible(doc)) { "Выделение изменилось. Выберите элементы ещё раз." }
        for (key in listOf("tiles","objects","areas","lights","decals")) {
            val rows=doc.rows(key)
            require((doc[key]==null || doc[key] is JsonArray) && rows.size==doc[key].arrayValue().size &&
                rows.map { it.text("id") }.toSet().size==rows.size && rows.none { it.text("id").isBlank() }) {
                "Сначала проверьте состав карты."
            }
        }
    }
    internal fun includingDependents(doc:JsonObject,ids:Set<String>):ModelSelection {
        val attached=doc.rows("objects").filter { it["placement"].objectValue().text("tileId") in ids }
        val group=ModelSelection(ids,objects+attached.map { it.text("id") })
        require(group==group.visible(doc)) { "Сначала покажите скрытые зависимые элементы." }
        return group
    }
    internal fun areas(doc:JsonObject,target:String?):JsonArray {
        val areas=doc.rows("areas")
        require(target==null || areas.count { it.text("id")==target }==1) { "Область больше недоступна." }
        return JsonArray(areas.map { row ->
            fun members(name:String,ids:Set<String>):JsonArray {
                val members=row[name].arrayValue()
                val values=ids.mapTo(linkedSetOf(),::JsonPrimitive)
                val kept=members.filterNot { it in values }
                return JsonArray(if (target!=null && target==row.text("id")) kept+values else kept)
            }
            JsonObject(row+mapOf("tileIds" to members("tileIds",tiles),"objectIds" to members("objectIds",objects)))
        })
    }
}

/** Move members between areas in a single change. Never leave a model
 * assigned to two areas or an empty new area after a failed placement. */
fun MapDraft.groupArea(chosen:ModelSelection,target:String?=null,create:String?=null):MapDraft {
    chosen.check(document)
    require(create==null || target==null)
    val next=if (create==null) document else area(create,false,false,DEFAULT_AREA_COLOR).document
    val id=if (create==null) target else next.rows("areas").last().text("id")
    val areas=chosen.areas(next,id)
    if (areas==document["areas"]) return this
    return change(SheetPatch(path=sheetPath("document","areas"),value=areas))
}

internal fun List<TileView>.dependentGroup(initial:Set<String>,levels:Map<String,Placement>):Set<String> {
    val ids=initial.toMutableSet()
    for (tile in sortedBy { it.level }) if (levels[tile.id]?.supports?.any { it in ids }==true) ids+=tile.id
    return ids
}

/** The confirmation and the write refer to the same snapshot. Removing
 * supports includes dependent levels and anchored visual children. */
class GroupRemoval(private val source:JsonObject,selected:ModelSelection,models:Map<String,TileModel>) {
    val group:ModelSelection
    val lights:Int
    val decals:Int
    val extra:Int
    init {
        selected.check(source)
        val tiles=source.tileViews(models)
        require(tiles.size==source.rows("tiles").size) { "Дождитесь загрузки каталога." }
        val ids=tiles.dependentGroup(selected.tiles,tiles.placements())
        group=selected.includingDependents(source,ids)
        lights=source.rows("lights").count(group::owns)
        decals=source.rows("decals").count(group::owns)
        extra=group.size-selected.size
    }
    fun apply(draft:MapDraft):MapDraft {
        require(draft.document==source) { "Карта изменилась. Выберите элементы ещё раз." }
        val next=source.toMutableMap()
        for (key in listOf("tiles","objects")) next[key]=JsonArray(source.rows(key).filterNot {
            group.includes(key,it.text("id"))
        })
        if ("areas" in source) next["areas"]=group.areas(source,null)
        for (key in listOf("lights","decals")) if (key in source) {
            val keep=source.rows(key).filterNot(group::owns)
            if (key=="decals" && keep.isEmpty()) next.remove(key) else next[key]=JsonArray(keep)
        }
        return draft.change(SheetPatch(path=sheetPath("document"),value=JsonObject(next)))
    }
}
