package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

/** A field declared by the catalogue type, active only for a matching reference. */
class InventoryParameter internal constructor(private val schema: JsonObject) {
    val key = schema.text("key")
    val name = schema.text("name").ifBlank { key }
    val kind = schema.text("type")
    val unit = schema.text("unit")
    val suffix = schema.text("suffix")
    val minimum = (schema["min"] as? JsonPrimitive)?.intOrNull
    val maximum = (schema["max"] as? JsonPrimitive)?.intOrNull
    val default = (schema["default"] as? JsonPrimitive)?.contentOrNull
    val costKey = schema.text("unit_cost_data_key")
    val weightKey = schema.text("unit_weight_data_key")
    val options = schema["options"].arrayValue().mapNotNull { option ->
        val row = option.objectValue()
        (row["value"] as? JsonPrimitive)?.takeUnless { it == JsonNull }?.let {
            it to row.text("label").ifBlank { it.content }
        }
    }.distinctBy { it.first.content }

    fun text(params: JsonObject): String =
        (params[key] as? JsonPrimitive)?.contentOrNull ?: default.orEmpty()

    fun value(input: String): JsonPrimitive? {
        val raw = input.trim().ifEmpty { default.orEmpty() }
        if (raw.isEmpty()) return null
        return when (kind) {
            "int" -> JsonPrimitive(requireNotNull(raw.toIntOrNull()?.takeIf {
                it >= (minimum ?: Int.MIN_VALUE) && it <= (maximum ?: Int.MAX_VALUE)
            }) { "Проверьте значение «$name»." })
            "select" -> requireNotNull(options.firstOrNull { it.first.content == raw }?.first) {
                "Выберите значение «$name»."
            }
            else -> JsonPrimitive(requireNotNull(raw.toBooleanStrictOrNull()) { "Проверьте значение «$name»." })
        }
    }

    fun label(params: JsonObject): String? {
        val raw = text(params)
        if (raw.isBlank() || suffix == "+" && raw.toIntOrNull() == 0) return null
        if (kind in setOf("bool", "boolean")) return name.takeIf { raw == "true" }
        val label = options.firstOrNull { it.first.content == raw }?.second ?: raw
        val displayed = if (suffix == "+" && raw.toIntOrNull()?.let { it > 0 } == true) "+$label" else label
        return listOf(displayed,unit).filter(String::isNotBlank).joinToString(" ")
    }
}

fun ItemType?.inventoryParameters(item: CatalogueItem): List<InventoryParameter> {
    if (this?.id != item.typeId) return emptyList()
    return instanceFields.arrayValue().filterIsInstance<JsonObject>().mapNotNull { schema ->
        val key = schema.text("key")
        if (key.isBlank() || schema.text("type") !in setOf("int", "select", "bool", "boolean")) return@mapNotNull null
        val filter = schema["applies_when"].objectValue()
        if (filter.isNotEmpty() && (filter.text("item_data_key").isBlank() || "value" !in filter ||
                item.data[filter.text("item_data_key")] != filter["value"])) return@mapNotNull null
        InventoryParameter(schema)
    }.distinctBy(InventoryParameter::key)
}
