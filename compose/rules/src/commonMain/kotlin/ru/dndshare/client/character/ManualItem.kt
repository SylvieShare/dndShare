package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.text

internal fun itemPounds(raw: String): Double? =
    raw.trim().replace(',','.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }

data class ManualItem(val name:String,val description:String="",val weight:String="",val consumable:Boolean=false,
                      val icon:Long?=null) {
    private val pounds get()=itemPounds(weight)
    val valid get()=name.trim().length in 1..150 && (weight.isBlank() || pounds!=null) && (icon==null || icon>0)

    fun fields(previous:JsonObject?=null):JsonObject {
        require(valid) { "Проверьте название и вес предмета." }
        return buildJsonObject {
            previous?.forEach { (k,v)->if (k !in setOf("name","desc","weight","consumable")) put(k,v) }
            put("name",name.trim())
            if (description.isNotBlank()) put("desc",description)
            pounds?.let { put("weight",it) }
            if (consumable) put("consumable",true)
        }
    }

    companion object {
        fun read(row:JsonObject):ManualItem {
            require(row["item_id"].referenceId()==null && row["magic_item_id"].referenceId()==null)
            val fields=row["override"].objectValue()
            return ManualItem(fields.text("name"),fields.text("desc"),fields.text("weight"),
                fields["consumable"]==JsonPrimitive(true),row["icon_preset_id"].referenceId())
        }
    }
}

fun CharacterSheet.editManualItem(original:JsonObject,next:ManualItem):List<SheetPatch> {
    val path=inventoryInstancePath(this,original.text("uid"))
    require(sheetValue(data,path)==original) { "Предмет изменился. Откройте его заново." }
    val before=ManualItem.read(original)
    return buildList {
        val fields=next.fields(original["override"].objectValue())
        if (fields!=original["override"]) add(SheetPatch(path=path+JsonPrimitive("override"),value=fields))
        if (next.icon!=before.icon) add(SheetPatch(path=path+JsonPrimitive("icon_preset_id"),value=next.icon?.let(::JsonPrimitive) ?: JsonNull))
    }
}
