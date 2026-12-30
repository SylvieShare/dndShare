package ru.dndshare.testing

import kotlinx.serialization.json.*
import kotlin.test.assertEquals

/** Compare the actual export in this invocation. Never read a previous build as the answer. */
internal fun verifyRules(name: String, actual: JsonElement) {
    val reference = requireNotNull(object {}.javaClass.getResourceAsStream("/legacy/$name.json")) {
        "Missing verified reference: $name"
    }.bufferedReader().use { Json.parseToJsonElement(it.readText()) }
    assertEquals(reference, canonicalRules(name, actual), "Changed rules for $name")
}

private val generatedId = Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")

/** Use a single identity table for all states, including keys of the inventory slot map. */
internal fun canonicalRules(name: String, actual: JsonElement): JsonElement {
    val ids = mutableMapOf<String,String>()
    fun declare(row: JsonElement, field: String, alias: String) {
        val id = row.jsonObject.getValue(field).jsonPrimitive.content
        require(generatedId.matches(id) && ids.put(id, alias) == null) { "Invalid or duplicate $field in $name" }
    }
    val selected = when (name) {
        "equipment" -> {
            val packed = actual.jsonObject.getValue("packed").jsonObject
            val bag = packed.getValue("items").jsonObject.getValue("sections").jsonArray.single().jsonObject
            bag.getValue("items").jsonArray.drop(1).forEachIndexed { index, item -> declare(item, "uid", "@item-$index") }
            val ready = actual.jsonObject.getValue("ready").jsonObject
            declare(ready.getValue("weapon").jsonArray.single(), "uid", "@weapon-0")
            actual
        }
        "map-groups" -> {
            val copied = actual.jsonObject.getValue("copied").jsonObject
            for (key in listOf("tiles", "objects", "areas", "decals", "lights")) {
                copied.getValue(key).jsonArray.forEachIndexed { index, row -> declare(row, "id", "@$key-$index") }
            }
            // Vue compares documents and placement. Transport patches have separate server tests.
            buildJsonObject {
                for (key in listOf("document", "models", "copied", "removed", "surfaceHeight", "turned", "mirrored"))
                    put(key, actual.jsonObject.getValue(key))
            }
        }
        else -> return actual
    }
    fun alias(value: String): String? {
        require(value !in ids.values) { "Unexpected placeholder in live data: $value" }
        return ids[value]
    }
    fun replace(value: JsonElement): JsonElement = when (value) {
        is JsonArray -> JsonArray(value.map(::replace))
        is JsonObject -> buildJsonObject {
            for ((key, child) in value) {
                val mapped = alias(key) ?: key
                require(put(mapped, replace(child)) == null) { "Duplicate reference $mapped" }
            }
        }
        is JsonPrimitive -> alias(value.content)?.let { JsonPrimitive(it) } ?: value
    }
    return replace(selected)
}
