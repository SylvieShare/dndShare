package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.text

/** Keep unsupported elements in the original document. User-facing indices
 * refer only to editable rows, while patches and resource IDs use raw slots. */
internal class ManualSheetRows<T : Any>(
    private val raw: List<JsonElement>, decode: (JsonElement) -> T?,
) {
    private val slots = mutableListOf<Int>()
    val visible = raw.mapIndexedNotNull { index, value ->
        decode(value)?.also { slots.add(index) }
    }
    val preserved get() = raw.size - visible.size

    fun remove(at: Int) = raw.toMutableList().apply { removeAt(slots[at]) }
    fun replace(at: Int, row: JsonElement) = raw.toMutableList().apply { set(slots[at], row) }
    fun move(from: Int, to: Int): List<JsonElement> {
        require(from in slots.indices && to in slots.indices)
        val rows = slots.map { raw[it] }.toMutableList()
        rows.add(to, rows.removeAt(from))
        return raw.toMutableList().also { result ->
            slots.forEachIndexed { index, slot -> result[slot] = rows[index] }
        }
    }
}

internal fun manualResourceRow(value: JsonElement): JsonObject? {
    val row = value as? JsonObject ?: return null
    if ("total" !in row && "title" !in row && "value" !in row) return null
    for (field in listOf("total", "value")) {
        val n = row[field] ?: continue
        if (n != JsonNull && (n as? JsonPrimitive)?.intOrNull == null) return null
    }
    if (row["title"] != null && row["title"] !is JsonPrimitive) return null
    return row
}

internal fun manualDefenseRow(value: JsonElement): JsonObject? {
    val row = value as? JsonObject ?: return null
    if ("damage_type" !in row || row.text("kind").ifBlank { "resistance" } !in defenseNames) return null
    val damage = row["damage_type"]
    if (damage != JsonNull && (damage as? JsonPrimitive)?.longOrNull == null &&
        ((damage as? JsonObject)?.get("id") as? JsonPrimitive)?.longOrNull == null) return null
    return row
}

internal fun proficiencyLabel(value: JsonElement): String? = when (value) {
    is JsonObject -> value.label()
    is JsonPrimitive -> value.takeIf { it.isString }?.content
    else -> null
}?.takeIf { it.isNotBlank() }

/** Append only newly learned labels. Existing rows, including repeated
 * opaque values, belong to the imported sheet and must not be deduplicated. */
internal fun MutableMap<String, JsonElement>.grantProficiencies(
    group: String, labels: List<String>, preview: Boolean,
) {
    if (labels.isEmpty()) return
    val current = this["proficiencies"]
    val groups = current.objectValue()
    val bucket = groups[group]
    if ((current != null && current != JsonNull && current !is JsonObject) ||
        (bucket != null && bucket != JsonNull && bucket !is JsonArray)) {
        require(preview) { "Не удалось добавить владения в раздел «$group». Формат раздела не поддерживается." }
        return
    }
    val raw = bucket.arrayValue()
    val known = raw.mapNotNull(::proficiencyLabel).mapTo(mutableSetOf()) { it.trim().lowercase() }
    val added = labels.filter { it.isNotBlank() && known.add(it.trim().lowercase()) }
    if (added.isNotEmpty())
        this["proficiencies"] = JsonObject(groups + (group to JsonArray(raw + added.map(::JsonPrimitive))))
}
