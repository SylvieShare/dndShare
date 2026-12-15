package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

data class ResourceList(val all:List<ResourceControl>,val shown:List<ResourceControl>)

fun resourceList(sheet:CharacterSheet,items:Map<Long,CatalogueItem>):ResourceList {
    val all=resourceControls(sheet,items)
    if (all.isEmpty()) return ResourceList(all,all)
    val elsewhere=buildSet {
        featureActions(sheet,items).mapNotNullTo(this) { it.resource?.key }
        featureWidgets(sheet,items).mapNotNullTo(this) { it.resource?.key }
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

fun ResourceControl.shortLabel()=when {
    shortRecovery() -> "Короткий отдых"
    longRecovery() -> "Длинный отдых"
    else -> ""
}

fun newPool()=buildJsonObject {
    put("title","");put("color_point","#c084fc");put("value",0);put("total",0)
    put("short_rest",false);put("long_rest",false)
}

data class ResourceDraft(
    val rows:List<JsonObject>,val visibility:JsonObject,
    private val source:JsonElement?,private val preferences:JsonElement?,
) {
    companion object {
        fun read(sheet:CharacterSheet):ResourceDraft {
            val raw=sheet.values["resources"]
            val preferences=sheet.values["resource_visibility"]
            require(raw==null || raw==JsonNull || raw is JsonArray && raw.all { it is JsonObject })
            require(preferences==null || preferences==JsonNull || preferences is JsonObject)
            return ResourceDraft(raw.arrayValue().filterIsInstance<JsonObject>(),preferences.objectValue(),raw,preferences)
        }
    }
    fun add()=copy(rows=rows+listOf(newPool()))
    fun remove(index:Int)=copy(rows=rows.toMutableList().apply { removeAt(index) })
    fun move(index:Int,to:Int):ResourceDraft {
        require(index in rows.indices && to in rows.indices)
        return copy(rows=rows.toMutableList().apply { add(to,removeAt(index)) })
    }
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
        return copy(rows=rows.toMutableList().apply { set(index,JsonObject(row)) })
    }
    fun show(resource:ResourceControl,visible:Boolean):ResourceDraft {
        require(!resource.key.startsWith("manual:"))
        return copy(visibility=JsonObject(visibility+(resource.key to JsonPrimitive(visible))))
    }
    fun changes(sheet:CharacterSheet):List<SheetPatch> {
        require(source==sheet.values["resources"] && preferences==sheet.values["resource_visibility"]) {
            "Ресурсы изменились. Откройте настройки заново."
        }
        return buildList {
            if (source.arrayValue()!=rows) add(SheetPatch(path=sheetPath("values","resources"),value=JsonArray(rows)))
            if (preferences.objectValue()!=visibility)
                add(SheetPatch(path=sheetPath("values","resource_visibility"),value=visibility))
        }
    }
}
