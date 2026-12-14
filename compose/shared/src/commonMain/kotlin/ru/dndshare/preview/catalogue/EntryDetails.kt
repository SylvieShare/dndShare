package ru.dndshare.preview.catalogue

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

/** Only resolve references declared by the catalogue schema, not every number called "id". */
internal data class EntryField(
    val title: String, val text: String = "", val depth: Int = 0, val rich: Boolean = false,
    val item: Long? = null, val suggest: Pair<Long, Long>? = null, val section: Boolean = false,
)

private fun JsonElement?.items(): List<JsonElement> = when (this) {
    null, JsonNull -> emptyList()
    is JsonArray -> this
    else -> listOf(this)
}

private fun JsonElement.identifier(): Long? =
    (if (this is JsonObject) get("id") else this).let { (it as? JsonPrimitive)?.longOrNull?.takeIf { id -> id > 0 } }

internal fun JsonObject.isVisible(row: JsonObject): Boolean {
    val rule = this["show_on"] as? JsonObject ?: return true
    val current = row[rule.text("key")] ?: return false
    val expected = rule["value"] ?: return false
    return current.items().any { it in expected.items() }
}

internal fun describeEntry(fields: JsonElement, data: JsonObject): List<EntryField> = buildList {
    fun visit(schema: JsonElement, row: JsonObject, depth: Int) {
        if (depth > 10) return
        for (field in schema.arrayValue().filterIsInstance<JsonObject>()) {
            val key = field.text("key")
            if (key.isEmpty() || !field.isVisible(row)) continue
            val caption = field.text("name").ifBlank { field.text("label").ifBlank { key } }
            val kind = field.text("type")
            val values = row[key].items()
            val nested = field["fields"]
            if (values.isEmpty()) add(EntryField(caption, "—", depth))
            for ((index, value) in values.withIndex()) {
                val label = if (values.size > 1) "$caption · ${index + 1}" else caption
                val id = value.identifier()
                val string = (value as? JsonPrimitive)?.contentOrNull
                val name = (value as? JsonObject)?.label().orEmpty()
                if (kind in setOf("object", "object_array") && value is JsonObject && nested is JsonArray) {
                    add(EntryField(label, depth = depth, section = true))
                    visit(nested, value, depth + 1)
                    continue
                }
                val dictionary = listOf("suggest_id", "suggest_type_id", "suggestTypeId").firstNotNullOfOrNull {
                    field[it]?.identifier()
                }
                add(when {
                    kind in setOf("item", "item_array") && id != null ->
                        EntryField(label, name.ifBlank { "Запись №$id" }, depth, item = id)
                    kind in setOf("suggest", "suggest_array") && id != null && dictionary != null ->
                        EntryField(label, name.ifBlank { "№$id" }, depth, suggest = dictionary to id)
                    kind == "bool" || kind == "boolean" ->
                        EntryField(label, when (string) { "true", "1" -> "Да"; "false", "0" -> "Нет"; else -> "—" }, depth)
                    kind == "description" -> EntryField(label, string.orEmpty(), depth, rich = true)
                    kind == "dice" -> EntryField(label, string?.replace('d','к') ?: "—", depth)
                    else -> EntryField(label, (string ?: name).ifBlank { "—" }, depth)
                })
            }
        }
    }
    visit(fields, data, 0)
}

@Composable
internal fun EntryDetails(repo: Catalogue, local: Library?, item: CatalogueItem, fields: JsonElement) {
    val nav = LocalNav.current
    val rows = remember(item, fields) { describeEntry(fields, item.data) }
    val refs = remember(rows) { rows.mapNotNull { it.item }.toSet() }
    val dictionaries = remember(rows) { rows.mapNotNull { it.suggest?.first }.toSet() }
    val names = rememberRequest(refs, local) {
        if (local != null) refs.mapNotNull { id -> local.entries[id]?.let { id to it } }.toMap()
        else repo.itemsByIds(refs)
    }
    val suggestions = rememberRequest(dictionaries, local) {
        if (local != null) local.metadata.suggests else repo.suggestions(dictionaries)
    }
    if (names.failure != null || suggestions.failure != null) {
        ShareTextButton({ names.retry(); suggestions.retry() }) { Text("Повторить загрузку связей") }
    }
    for (row in rows) {
        Column(Modifier.fillMaxWidth().padding(start = (row.depth.coerceAtMost(3) * 12).dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            when {
                row.section -> {
                    HorizontalDivider(color = Share.colors.border)
                    Text(row.title, fontWeight = FontWeight.Bold)
                }
                row.item != null -> {
                    val linked = names.value?.get(row.item)
                    ShareValueRow(row.title, linked?.name ?: row.text, filled = true,
                        onClick = if (row.item == item.id) null else ({ nav.go("/handbook/item/" + row.item) }))
                }
                row.suggest != null -> {
                    val (type, id) = row.suggest
                    val value = suggestions.value?.get(type.toString())?.find { it.id == id }?.value
                    ShareValueRow(row.title, value ?: row.text, filled = true,
                        onClick = { nav.go("/handbook/dictionary/$type/$id") })
                }
                row.rich || row.text.length > 100 -> {
                    Kicker(row.title)
                    RichDescription(row.text)
                }
                else -> ShareValueRow(row.title, plain(row.text))
            }
        }
    }
}
