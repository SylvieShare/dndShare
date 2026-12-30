package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

data class ResourceList(val all:List<ResourceControl>,val shown:List<ResourceControl>)

fun resourceList(sheet:CharacterSheet,items:Map<Long,CatalogueItem>,limits:Map<String,PoolRecovery> = emptyMap()):ResourceList {
    val all=resourceControls(sheet,items,limits=limits)
    if (all.isEmpty()) return ResourceList(all,all)
    val elsewhere=buildSet {
        featureActions(sheet,items,all).mapNotNullTo(this) { it.resource?.key }
        featureWidgets(sheet,items,all).mapNotNullTo(this) { it.resource?.key }
        val equipped=sheet.values["weapon"].arrayValue().mapTo(mutableSetOf()) { it.objectValue().text("uid") }
        all.filter { it.owner?.valueId=="magic_items" && it.owner.entryKey in equipped }.mapTo(this) { it.key }
    }
    val preferences=sheet.values["resource_visibility"].objectValue()
    return ResourceList(all,all.filter { row ->
        row.key.startsWith("manual:") ||
            ((preferences[row.key] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull ?: (row.key !in elsewhere))
    })
}

fun resourcePosition(resource:ResourceControl,point:Int):Int {
    require(point in 1..resource.total)
    return if (point<=resource.value) point-1 else point
}

fun newPool()=buildJsonObject {
    put("title","");put("color_point","#c084fc");put("value",0);put("total",0)
    put("short_rest",false);put("long_rest",false)
}

data class ResourceDraft(
    private val entries:List<JsonElement>,val visibility:JsonObject,
    private val source:JsonElement?,private val preferences:JsonElement?,
) {
    companion object {
        fun read(sheet:CharacterSheet):ResourceDraft {
            val raw=sheet.values["resources"]
            val preferences=sheet.values["resource_visibility"]
            return ResourceDraft(raw.arrayValue(),preferences.objectValue(),raw,preferences)
        }
    }
    private val editable=ManualSheetRows(entries,::manualResourceRow)
    val rows get()=editable.visible
    val preserved get()=editable.preserved
    val canEditRows get()=source==null || source==JsonNull || source is JsonArray
    val canEditVisibility get()=preferences==null || preferences==JsonNull || preferences is JsonObject
    fun add():ResourceDraft {
        require(canEditRows)
        return copy(entries=entries+listOf(newPool()))
    }
    fun remove(index:Int)=copy(entries=editable.remove(index))
    fun move(index:Int,to:Int)=copy(entries=editable.move(index,to))
    fun update(index:Int,key:String,value:JsonPrimitive):ResourceDraft {
        val before=rows[index]
        require(key in setOf("title","color_point","total","short_rest","long_rest"))
        if (key in setOf("short_rest","long_rest")) require(!value.isString && value.booleanOrNull!=null)
        if (key=="color_point") require(Regex("#[0-9a-fA-F]{6}").matches(value.content))
        val row=before.toMutableMap()
        if (key=="total") {
            val count=value.number(-1)
            require(count>=0 && !value.isString)
            row["value"]=JsonPrimitive(before["value"].number().coerceIn(0,count))
        }
        row[key]=value
        return copy(entries=editable.replace(index,JsonObject(row)))
    }
    fun supportsVisibility(resource:ResourceControl):Boolean {
        val raw=visibility[resource.key]
        return canEditVisibility && (raw==null || raw==JsonNull ||
            raw is JsonPrimitive && !raw.isString && raw.booleanOrNull!=null)
    }
    fun show(resource:ResourceControl,visible:Boolean):ResourceDraft {
        require(supportsVisibility(resource) && !resource.key.startsWith("manual:"))
        return copy(visibility=JsonObject(visibility+(resource.key to JsonPrimitive(visible))))
    }
    fun changes(sheet:CharacterSheet):List<SheetPatch> {
        require(source==sheet.values["resources"] && preferences==sheet.values["resource_visibility"]) {
            "Ресурсы изменились. Откройте настройки заново."
        }
        return buildList {
            if (canEditRows && source.arrayValue()!=entries) add(SheetPatch(path=sheetPath("values","resources"),value=JsonArray(entries)))
            if (canEditVisibility && preferences.objectValue()!=visibility)
                add(SheetPatch(path=sheetPath("values","resource_visibility"),value=visibility))
        }
    }
}
