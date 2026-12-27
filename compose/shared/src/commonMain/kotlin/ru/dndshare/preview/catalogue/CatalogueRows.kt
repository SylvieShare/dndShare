package ru.dndshare.preview.catalogue

import androidx.compose.runtime.*
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.dndshare.client.character.*

private val keyFields = mapOf(
    "class_resources" to "key", "weapon_notes" to "key", "variants" to "value",
    "item_choices" to "key", "item_creation" to "key",
)
private val progressions = setOf("class_resources.scaling", "spellcasting.known_progression",
    "spellcasting.unrestricted_progression")
private val diceRows = setOf("attacks","universe_attacks","damage.dices","damage.addon","heal.dices","heal.addon")
private val names = listOf("title","label","name")

internal fun JsonObject.rowName(): String = names.firstNotNullOfOrNull { text(it).trim().ifBlank { null } }.orEmpty()

internal fun rowDefaults(fields: List<JsonObject>) = buildJsonObject {
    for (field in fields) {
        val key = field.text("key")
        if (key.isEmpty() || field.fixed()) continue
        val initial = field["default"] ?: if (field.text("type") == "item") JsonNull else continue
        put(key, initial)
    }
}

private val russian = "абвгдеёжзийклмнопрстуфхцчшщъыьэюя".toList().zip(
    "a b v g d e e zh z i y k l m n o p r s t u f kh ts ch sh shch - y - e yu ya".split(" ")
).toMap()
private val separators = Regex("[^a-z0-9]+")

internal fun uniqueEntryKey(title: String, used: Set<String>): String {
    val raw = buildString {
        for (c in title.lowercase()) {
            val part = russian[c]
            if (part != "-") append(part ?: c.toString())
        }
    }
    val base = raw.replace(separators,"_").trim('_')
    if (base.isEmpty() || base !in used) return base
    var i = 2
    while (base + "_" + i in used) i++
    return base + "_" + i
}

internal fun rowKey(path: String, fields: List<JsonObject>): String? =
    fields.firstOrNull { it["createKey"] == JsonPrimitive(true) }?.text("key")
        ?: keyFields[path]?.takeIf { key -> fields.any { it.text("key") == key && !it.fixed() } }

/** Identity and manual key mode belong to the editor, never to the saved payload. */
internal class EntryBranch(val path: String = "", val fresh: Boolean = false) {
    private val children = mutableMapOf<String, MutableList<EntryBranch>>()
    private var automatic: Boolean? = null
    var open by mutableStateOf<Boolean?>(null)
    val expanded = mutableStateMapOf<String, Boolean>()

    fun childPath(field: String) = if (path.isEmpty()) field else "$path.$field"
    fun rows(field: String, size: Int): MutableList<EntryBranch> {
        val list = children.getOrPut(field) { mutableListOf() }
        while (list.size < size) list.add(EntryBranch(childPath(field)))
        while (list.size > size) list.removeAt(list.lastIndex)
        return list
    }

    fun update(before: JsonObject, after: JsonObject, key: String?, siblings: List<JsonElement>, index: Int): JsonObject {
        if (key == null) return after
        if (before[key] != after[key]) automatic = false
        if (automatic == null) automatic = before[key] == null || before[key] == JsonNull
        if (automatic != true || before.rowName() == after.rowName()) return after
        val used = siblings.mapIndexedNotNull { i, row -> if (i == index) null else (row as? JsonObject)?.text(key) }.toSet()
        return JsonObject(after + (key to JsonPrimitive(uniqueEntryKey(after.rowName(),used))))
    }
}

internal fun repeatedIssue(path: String, fields: List<JsonObject>, rows: JsonArray): String? {
    val key = rowKey(path,fields)
    val seen = mutableMapOf<String,Int>()
    fun unique(value: String, index: Int, label: String): String? {
        val other = seen.put(value,index) ?: return null
        return "Строки $other и $index · $label повторяется."
    }
    for ((i,raw) in rows.withIndex()) {
        val row = raw as? JsonObject ?: continue
        val n = i + 1
        if (key != null) {
            val value = row.text(key).trim()
            if (value.isEmpty()) return "Строка $n · укажите ключ."
            unique(value,n,"ключ «$value»")?.let { return it }
        }
        if (path in progressions) {
            val level = row.text("level").toIntOrNull()
            if (level == null || level !in 1..20) return "Строка $n · укажите уровень от 1 до 20."
            unique(level.toString(),n,"уровень $level")?.let { return it }
        }
        if (path == "item_choices" && row["option_item_ids"].arrayValue().isEmpty())
            return "Строка $n · добавьте варианты снаряжения."
        if (path in diceRows && row.text("dice_id").trim() in setOf("", "0") && (row["dice_id"].referenceId() ?: 0L) <= 0)
            return "Строка $n · выберите кость."
    }
    return null
}
