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
    charges: Map<String,String> = emptyMap(),
): SheetPatch {
    require(count in 1..1_000_000 && slot >= 0)
    require(item?.hidden != true && (item != null || name.trim().isNotEmpty())) { "Выберите или назовите предмет." }
    val model = normalizeInventorySpaces(sheet.values["items"].objectValue())
    val sections = model["sections"].arrayValue().map { it.jsonObject }.toMutableList()
    val index = sections.indexOfFirst { it.text("id") == space }
    require(index >= 0) { "Хранилище больше недоступно." }
    val section = sections[index]
    val slots = section["slots"].objectValue()
    require(slots.values.none { it.number(-1) == slot }) { "Ячейка уже занята." }
    val uid = Uuid.random().toString()
    val entry = buildJsonObject {
        put("uid", uid)
        put("item_id", item?.id?.let(::JsonPrimitive) ?: JsonNull)
        put("count", count)
        put("params", buildJsonObject {
            if (item?.data?.text("measurement") == "length") put("length_ft", 50)
            if (item!=null) newItemParams(item,charges).forEach { (key,value) -> put(key,value) }
        })
        put("override", if (item == null) buildJsonObject { put("name", name.trim()) } else JsonNull)
    }
    sections[index] = JsonObject(section + mapOf(
        "items" to JsonArray(section["items"].arrayValue() + entry),
        "slots" to JsonObject(slots + (uid to JsonPrimitive(slot))),
    ))
    return SheetPatch(path = sheetPath("values","items"), value = JsonObject(model + ("sections" to JsonArray(sections))))
}
