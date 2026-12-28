package ru.dndshare.data

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.text

// Geometry, lights, surfaces, placements and decals share references. They are always one choice.
enum class MapPart { Title, Grid, Tags, Cameras, Scene }
enum class MapSource { Device, Server }

private fun group(key:String)=when(key) {
    "grid" -> MapPart.Grid
    "tags" -> MapPart.Tags
    "cameras" -> MapPart.Cameras
    else -> MapPart.Scene
}

class MapReview internal constructor(val device:SavedMap,val server:SavedMap) {
    private val base=device.draft.remote.getValue("document").jsonObject
    private val mine=device.draft.document
    private val theirs=server.draft.document
    private val parts=(base.keys+mine.keys+theirs.keys).groupBy(::group)
    private fun differs(part:MapPart,left:JsonObject,right:JsonObject)=
        parts[part].orEmpty().any { left[it]!=right[it] }
    private val localTitle=device.title.trim()
    private val oldTitle=device.draft.remote.text("name")

    init { require(device.id==server.id && server.editable && !server.dirty) }

    val conflicts=MapPart.entries.filter { part ->
        if (part==MapPart.Title) localTitle!=oldTitle && server.title!=oldTitle && localTitle!=server.title
        else differs(part,base,mine) && differs(part,base,theirs) && differs(part,mine,theirs)
    }

    internal fun resolve(choices:Map<MapPart,MapSource>):SavedMap {
        require(choices.keys==conflicts.toSet())
        fun local(part:MapPart)=when(choices[part]) {
            MapSource.Device -> true
            MapSource.Server -> false
            null -> if (part==MapPart.Title) localTitle!=oldTitle else differs(part,base,mine)
        }
        val name=if (local(MapPart.Title)) localTitle else server.title
        val merged=buildJsonObject {
            for ((part,keys) in parts) {
                val source=if (local(part)) mine else theirs
                for (key in keys) source[key]?.let { put(key,it) }
            }
        }
        val draft=when {
            merged==theirs -> server.draft
            theirs==base && merged==mine -> server.draft.copy(edits=device.draft.edits)
            else -> server.draft.change(SheetPatch(path=sheetPath("document"),value=merged))
        }
        return server.copy(title=name,draft=draft)
    }
}
