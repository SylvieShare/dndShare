package ru.dndshare.preview.catalogue

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

/** Schema paths, not the shape of the value, determine which IDs may be resolved. */
internal data class EntryField(
    val title:String, val text:String="", val depth:Int=0, val rich:Boolean=false,
    val item:Long?=null, val suggest:Pair<Long,Long>?=null, val section:Boolean=false,
    val root:String="", val path:String="",
)

internal fun JsonElement?.parts():List<JsonElement> = when(this) {
    null,JsonNull -> emptyList()
    is JsonArray -> filterNot { it==JsonNull }
    else -> listOf(this)
}

internal fun JsonElement?.scalar()=(this as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

internal fun JsonObject.isVisible(row:JsonObject):Boolean {
    val rule=this["show_on"] as? JsonObject ?: return true
    val current=row[rule.text("key")] ?: return false
    val expected=rule["value"] ?: return false
    return current.parts().any { it in expected.parts() }
}

internal fun JsonObject.option(raw:String):String =
    this["options"].arrayValue().firstOrNull { it.objectValue().text("value")==raw }
        .objectValue().text("label").ifBlank { this["filter_labels"].objectValue().text(raw) }.ifBlank { raw }

internal fun JsonObject.dictionaryId()=listOf("suggest_id","suggest_type_id","suggestTypeId")
    .firstNotNullOfOrNull { this[it].referenceId()?.takeIf { id->id>0 } }

internal fun JsonObject.captionFor(key:String):String=text("name").ifBlank {
    text("label").ifBlank { readableKey(key) }
}

internal fun readableKey(key:String)=key.replace('_',' ').replaceFirstChar { it.uppercase() }

/** Keep zero and explicit false. Remove empty parents together with their children. */
internal fun describeEntry(fields:JsonElement,data:JsonObject):List<EntryField> {
    val result=mutableListOf<EntryField>()
    fun visit(schema:JsonElement,row:JsonObject,prefix:String,depth:Int) {
        if (depth>10) return
        for (original in schema.arrayValue().filterIsInstance<JsonObject>()) {
            val key=original.text("key")
            if (key.isBlank() || !original.isVisible(row)) continue
            val field=catalogueSpec(original)
            val path=prefix+key
            val root=path.substringBefore('.')
            val kind=field.text("type")
            val title=field.captionFor(key)
            val values=row[key].parts()
            for ((index,value) in values.withIndex()) {
                val label=if (values.size>1 && kind=="object_array") "$title · ${index+1}" else title
                val nested=field["fields"] as? JsonArray
                if (kind in setOf("object","object_array") && value is JsonObject && !nested.isNullOrEmpty()) {
                    val start=result.size
                    val caption=if (kind=="object_array") value.text("name").ifBlank { value.text("title") }.ifBlank { label } else label
                    result.add(EntryField(caption,depth=depth,section=true,root=root,path=path))
                    visit(nested,value,"$path.",depth+1)
                    if (result.size==start+1) result.removeAt(start)
                    continue
                }
                val id=(if (value is JsonObject) value["id"] else value).scalar().toLongOrNull()?.takeIf { it>0 }
                val dictionary=field.dictionaryId()
                val raw=value.scalar()
                val name=value.objectValue().label()
                val line=when {
                    kind in setOf("item","item_array") && id!=null ->
                        EntryField(label,name.ifBlank { "Запись №$id" },depth,item=id)
                    kind in setOf("suggest","suggest_array") && dictionary!=null && id!=null ->
                        EntryField(label,name.ifBlank { "№$id" },depth,suggest=dictionary to id)
                    kind in setOf("bool","boolean") -> when(raw){
                        "true","1" -> EntryField(label,"Да",depth)
                        "false","0" -> EntryField(label,"Нет",depth)
                        else -> null
                    }
                    kind=="description" && raw.isNotBlank() -> EntryField(label,raw,depth,rich=true)
                    kind=="dice" && raw.isNotBlank() -> EntryField(label,raw.replace('d','к'),depth)
                    raw.isNotBlank() -> EntryField(label,field.option(raw),depth)
                    name.isNotBlank() -> EntryField(label,name,depth)
                    else -> null
                }
                if (line!=null) result.add(line.copy(root=root,path=path))
            }
        }
    }
    visit(fields,data,"",0)
    return result
}
