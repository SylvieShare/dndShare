package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

data class ItemOption(val key:String,val name:String,val mechanic:JsonObject)

data class ItemUse(
    val uid:String,val source:String,val itemId:Long,val name:String,val count:Int,
    val options:List<ItemOption>,val mechanic:JsonObject,
) {
    fun chosen(key:String):JsonObject {
        if (options.isEmpty()) {
            require(key.isEmpty())
            return mechanic
        }
        val item=requireNotNull(options.singleOrNull { it.key==key }) { "Выберите вариант применения." }
        return JsonObject(mechanic+item.mechanic)
    }

    /** The server reserves a single unit. Never send local HP, effects, a stack
     * count, or rolled dice as instructions to the server. */
    fun fields(key:String):JsonObject {
        chosen(key)
        return buildJsonObject {
            put("source",source)
            put("entryUid",uid)
            put("optionKey",key)
        }
    }
}

fun JsonObject.inventoryReference() =
    this["magic_item_id"].referenceId()?.takeIf { it>0 } ?: this["item_id"].referenceId()?.takeIf { it>0 }

/** Losing magic leaves the physical base intact. Expiry removes the unit itself. */
fun JsonObject.hasPhysicalUnit(): Boolean =
    this["count"].number(1) > 0 &&
        this["params"].objectValue()["creation"].objectValue()["expired"] != JsonPrimitive(true)

fun JsonObject.activeUnit(): Boolean =
    hasPhysicalUnit() && this["params"].objectValue()["magic"].objectValue()["lost"] != JsonPrimitive(true)

fun CharacterSheet.usableItem(source:String,uid:String,item:CatalogueItem):ItemUse {
    require(templateName=="DND5" && uid.isNotBlank() && uid.encodeToByteArray().size<=200)
    val entry=when (source) {
        "items" -> inventoryEntry(values["items"].objectValue(),uid)
        "weapon" -> values["weapon"].arrayValue().filterIsInstance<JsonObject>().singleOrNull { it.text("uid")==uid }
        else -> null
    }
    require(entry!=null && entry.inventoryReference()==item.id && entry.activeUnit()) {
        "Предмет больше недоступен. Обновите лист."
    }
    val raw=entry["count"]
    val count=if (raw==null || raw==JsonNull) 1 else {
        require(raw is JsonPrimitive && !raw.isString) { "Проверьте количество предметов." }
        raw.intOrNull ?: 0
    }
    require(count in 1..999) { "Для применения требуется от 1 до 999 единиц в стопке." }
    val usable=item.data["usable"] as? JsonObject ?: throw IllegalArgumentException("Для предмета не задано применение.")
    val choices=usable["choices"]
    require(choices==null || choices==JsonNull || choices is JsonArray)
    val options=choices.arrayValue().map { choice ->
        val row=choice.objectValue()
        val key=row.text("key")
        require(key.isNotBlank() && key.encodeToByteArray().size<=100) { "Проверьте варианты применения в справочнике." }
        ItemOption(key,row.text("name").ifBlank { key },row)
    }
    require(options.distinctBy { it.key }.size==options.size) { "У вариантов применения совпадают ключи." }
    return ItemUse(uid,source,item.id,entry["override"].objectValue().text("name").ifBlank { item.name },
        count,options,usable)
}
