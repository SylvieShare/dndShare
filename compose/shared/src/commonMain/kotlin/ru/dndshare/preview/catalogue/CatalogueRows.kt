package ru.dndshare.preview.catalogue

import androidx.compose.runtime.*
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.dndshare.client.character.*

internal fun JsonObject.objectRows(key:String) = this[key].arrayValue().filterIsInstance<JsonObject>()

private val optionalKeys = setOf("feature_actions","feature_actions.menu_effects","weapon_damage","status_effects","sheet_widgets","usable.status_effects","usable.choices.status_effects")
private val keyFields = optionalKeys.associateWith { "key" } + mapOf(
    "weapon_uses" to "key", "weapon_uses.steps" to "key",
    "confirmed_uses" to "key", "usable.choices" to "key",
    "use_resources" to "key", "choices" to "key", "choices.options" to "value",
    "class_resources" to "key", "weapon_notes" to "key", "variants" to "value",
    "item_choices" to "key", "item_creation" to "key",
)
private val progressions = setOf("scaling","display_scaling","class_resources.scaling", "spellcasting.known_progression",
    "spellcasting.unrestricted_progression")
private val diceRows = setOf("attacks","universe_attacks","damage.dices","damage.addon","heal.dices","heal.addon")
private val names = listOf("title","label","name")

internal fun JsonObject.rowName(): String = names.firstNotNullOfOrNull { text(it).trim().ifBlank { null } }.orEmpty()

internal fun rowDefaults(fields: List<JsonObject>, path: String = "") = buildJsonObject {
    if (path == "use_resources" && fields.any { it.text("key")=="max_use" }) put("max_use",1)
    if (path == "prereq.min_stats") put("value",13)
    if (path == "feature_actions.menu_effects") {
        put("kind","adjust_counter")
        put("delta",1)
        put("min",0)
        put("tone","accent")
    }
    for (field in fields) {
        val key = field.text("key")
        if (key.isEmpty() || field.fixed()) continue
        if (path=="use_resources" && key in setOf("max_use_stat_multiplier","max_use_min","max_use_bonus")) continue
        if (path=="weapon_damage" && key in setOf("resource_cost","dice_count_rounding")) continue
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

    fun update(before: JsonObject, after: JsonObject, key: String?, siblings: List<JsonElement>, index: Int, effectName: String? = null): JsonObject {
        if (key == null) return after
        if (before[key] != after[key]) automatic = false
        if (path == "sheet_widgets" && before.text("kind") == "note" && after.text("kind") != "note") {
            automatic = true
            val used = siblings.mapIndexedNotNull { i, row -> if (i == index) null else (row as? JsonObject)?.text(key) }.toSet()
            return JsonObject(after + (key to JsonPrimitive(uniqueEntryKey(after.rowName(),used))))
        }
        if (automatic == null) automatic = before[key] == null || before[key] == JsonNull
        fun title(row:JsonObject) = if (path=="choices") row.text("text").trim() else row.rowName()
        if (automatic != true || effectName == null && title(before) == title(after)) return after
        val used = siblings.mapIndexedNotNull { i, row -> if (i == index) null else (row as? JsonObject)?.text(key) }.toSet()
        return JsonObject(after + (key to JsonPrimitive(uniqueEntryKey(effectName ?: title(after),used))))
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
        if (key != null && !(path=="sheet_widgets" && row.text("kind")=="note")) {
            val value = row.text(key).trim()
            if (value.isEmpty() && path !in optionalKeys) return "Строка $n · укажите ключ."
            if (value.isNotEmpty()) unique(value,n,"ключ «$value»")?.let { return it }
        }
        if (path in progressions) {
            val level = row.text("level").toIntOrNull()
            if (level == null || level !in 1..20) return "Строка $n · укажите уровень от 1 до 20."
            if (path == "scaling" && row["uses"] != null && row["uses"] != JsonNull && (row.text("uses").toIntOrNull() ?: -1) < 0)
                return "Строка $n · укажите целое число использований от нуля."
            unique(level.toString(),n,"уровень $level")?.let { return it }
        }
        if (path == "item_choices" && row["option_item_ids"].arrayValue().isEmpty())
            return "Строка $n · добавьте варианты снаряжения."
        if (path in diceRows && row.text("dice_id").trim() in setOf("", "0") && (row["dice_id"].referenceId() ?: 0L) <= 0)
            return "Строка $n · выберите кость."
    }
    return null
}
