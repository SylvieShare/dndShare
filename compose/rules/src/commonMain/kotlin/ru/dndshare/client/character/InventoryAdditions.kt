package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import kotlin.uuid.Uuid

fun inventoryShelfPatch(sheet: CharacterSheet, source: String?, name: String): SheetPatch {
    val title = name.trim()
    require(title.length in 1..120) { "Укажите название до 120 символов." }
    val model = normalizeInventorySpaces(sheet.values["items"].objectValue())
    val sections = model["sections"].arrayValue().map { it.jsonObject }.toMutableList()
    if (source != null) {
        val index = sections.indexOfFirst { it.text("id") == source }
        require(index >= 0) { "Хранилище больше недоступно." }
        sections[index] = JsonObject(sections[index] + ("name" to JsonPrimitive(title)))
    } else {
        sections += buildJsonObject {
            put("id", Uuid.random().toString())
            put("name", title)
            put("items", JsonArray(emptyList()))
            put("slots", JsonObject(emptyMap()))
        }
    }
    return SheetPatch(path = sheetPath("values", "items"), value = JsonObject(model + ("sections" to JsonArray(sections))))
}

fun inventoryInsertPatch(
    sheet: CharacterSheet, space: String, slot: Int, item: CatalogueItem?, name: String, count: Int,
    charges: Map<String,String> = emptyMap(),customized:JsonObject?=null,manual:ManualItem?=null,
    type: ItemType? = null,
): SheetPatch {
    require(manual==null || (item==null && customized==null))
    require(count in 1..1_000_000 && slot >= 0)
    require(item?.hidden != true && (item != null || name.trim().isNotEmpty())) { "Выберите или назовите предмет." }
    val model = normalizeInventorySpaces(sheet.values["items"].objectValue())
    val sections = model["sections"].arrayValue().map { it.jsonObject }.toMutableList()
    val index = sections.indexOfFirst { it.text("id") == space }
    require(index >= 0) { "Хранилище больше недоступно." }
    val section = sections[index]
    val slots = section["slots"].objectValue()
    require(slots.values.none { it.number(-1) == slot }) { "Ячейка уже занята." }
    require(item?.typeId!=19L || count<=999) { "Добавьте не более 999 экземпляров за раз." }
    if (item?.typeId==19L) {
        require(customized!=null && customized.inventoryReference()==item.id) {
            "Настройте магический предмет."
        }
    } else require(customized==null)
    val copies=if (item?.typeId==19L) count else 1
    val current=section["items"].arrayValue().toMutableList()
    val positions=slots.toMutableMap()
    val occupied=slots.values.mapTo(mutableSetOf()) { it.number(-1) }
    var cursor=0
    repeat(copies) { i ->
        val uid=Uuid.random().toString()
        val at=if (i==0) slot else {
            while (cursor in occupied) cursor++
            cursor
        }
        val entry=buildJsonObject {
            put("uid",uid)
            put("count",if(item?.typeId==19L) 1 else count)
            if (customized!=null) {
                for (field in listOf("item_id","magic_item_id","params")) customized[field]?.let { put(field,it) }
            } else {
                put("item_id",item?.id?.let(::JsonPrimitive) ?: JsonNull)
                put("params",buildJsonObject {
                    if (type?.instanceFields !is JsonArray && item?.data?.text("measurement")=="length") put("length_ft",50)
                    if (item!=null) {
                        for (field in type.inventoryParameters(item)) {
                            field.default?.let { default -> runCatching { field.value(default) }.getOrNull() }
                                ?.let { put(field.key,it) }
                        }
                        newItemParams(item,charges).forEach { (key,value) -> put(key,value) }
                    }
                })
            }
            if (item==null) {
                val draft=manual ?: ManualItem(name)
                put("override",draft.fields())
                draft.icon?.let { put("icon_preset_id",it) }
            } else put("override",JsonNull)
        }
        current+=entry
        positions[uid]=JsonPrimitive(at)
        occupied+=at
    }
    sections[index]=JsonObject(section+mapOf("items" to JsonArray(current),"slots" to JsonObject(positions)))
    return SheetPatch(path=sheetPath("values","items"),value=JsonObject(model+("sections" to JsonArray(sections))))
}
