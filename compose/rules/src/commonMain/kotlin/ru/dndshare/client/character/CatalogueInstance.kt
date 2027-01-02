package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

data class CatalogueInstanceInput(
    val name: String,
    val description: String,
    val weight: String = "",
    val consumable: Boolean = false,
)

fun CatalogueItem?.inventoryConsumable(entry: JsonObject): Boolean = isPotion() ||
    ((entry["override"].objectValue()["consumable"] as? JsonPrimitive)?.booleanOrNull
        ?: (this?.data?.get("consumable") == JsonPrimitive(true)))

fun CatalogueItem.instanceInput(entry: JsonObject): CatalogueInstanceInput {
    val own = entry["override"].objectValue()
    return CatalogueInstanceInput(own.text("name").ifBlank { name },
        (own["desc"] as? JsonPrimitive)?.contentOrNull ?: data.text("desc"),
        own.text("weight"), inventoryConsumable(entry))
}

fun CharacterSheet.editCatalogueInstance(
    original: JsonObject,
    item: CatalogueItem,
    type: ItemType?,
    input: CatalogueInstanceInput,
    editedParameters: Map<String, String>,
): List<SheetPatch> {
    require(item.id > 0 && original.inventoryReference() == item.id)
    val uid = original.text("uid").also { require(it.isNotBlank()) }
    val current = inventoryEntry(values["items"].objectValue(), uid)
    require(current == original) { "Предмет изменился. Откройте его заново." }
    val path = inventoryInstancePath(this, uid)
    val name = input.name.trim()
    val weight = itemPounds(input.weight)
    require(name.isNotEmpty() && (input.weight.isBlank() || weight != null)) { "Проверьте название и вес предмета." }
    val previous = original["override"].objectValue()
    val overrides = buildJsonObject {
        previous.forEach { (key,value) -> if (key !in catalogueOverrideFields) put(key,value) }
        if (name != item.name) put("name",name)
        if (input.description != item.data.text("desc")) put("desc",input.description)
        if (weight != null) put("weight",weight)
        if (!item.isPotion() && input.consumable != item.inventoryConsumable(JsonObject(emptyMap())))
            put("consumable",input.consumable)
    }
    return buildList {
        if (overrides != previous) {
            val raw = original["override"]
            require(raw == null || raw == JsonNull || raw is JsonObject) { "Поля предмета имеют неизвестный формат." }
            add(SheetPatch(path = path + JsonPrimitive("override"),
                value = if (overrides.isEmpty()) JsonNull else overrides))
        }
        if (editedParameters.isNotEmpty()) {
            val raw = original["params"]
            require(raw == null || raw == JsonNull || raw is JsonObject) { "Параметры предмета имеют неизвестный формат." }
            val before = raw.objectValue()
            val fields = type.inventoryParameters(item).associateBy(InventoryParameter::key)
            val after = before.toMutableMap()
            for ((key, text) in editedParameters) {
                val field = requireNotNull(fields[key]) { "Поле больше недоступно для этого предмета." }
                require(before[key] == null || before[key] is JsonPrimitive) { "Поле «${field.name}» имеет неизвестный формат." }
                val value = field.value(text)
                if (value == null) after.remove(key) else after[key] = value
            }
            if (after != before) add(SheetPatch(path = path + JsonPrimitive("params"), value = JsonObject(after)))
        }
    }
}

private val catalogueOverrideFields = setOf("name", "desc", "weight", "consumable")
