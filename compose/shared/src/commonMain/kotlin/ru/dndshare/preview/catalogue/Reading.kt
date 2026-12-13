package ru.dndshare.preview.catalogue

import ru.dndshare.preview.*

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.resources.Res
import ru.sylvieshare.ui.*

@Composable
internal fun ItemPage(repo: Catalogue, id: Long, local: Library?) {
    val request = rememberRequest(id, local, cache = { local?.entries?.get(id) }) {
        local?.entries?.get(id) ?: repo.item(id)
    }
    Loaded(request) { item ->
        Page {
            val artwork = item.coverImageUrl ?: item.iconImageUrl
            if (artwork != null) Artwork(artwork, item.name, Modifier.size(132.dp))
            Display(item.name, 32f)
            item.nameEn?.let { ShareHint(it) }
            if (item.contentSources.isNotEmpty()) Kicker(item.contentSources.joinToString(" · ") { it.name })
            val fields = mapOf("level" to "Уровень", "school" to "Школа", "time" to "Время",
                "range" to "Дистанция", "duration" to "Длительность", "weight" to "Вес", "price" to "Цена",
                "speed" to "Скорость", "size" to "Размер", "rarity" to "Редкость", "source" to "Источник")
            for ((key, name) in fields) {
                val raw = item.data[key]
                val value = if (raw is JsonObject) raw.label() else item.data.text(key)
                if (value.isNotBlank()) ShareValueRow(name, plain(value))
            }
            val descriptions = listOf("desc", "description", "text", "higher_levels", "special", "notes")
                .map { plain(item.data.text(it)) }.filter { it.isNotBlank() }.distinct()
            for (paragraph in descriptions) Text(paragraph, style = MaterialTheme.typography.bodyLarge)
            if (descriptions.isEmpty()) ShareHint("Текстовое описание отсутствует.")
        }
    }
}

private fun JsonObject.strings(name: String) = this[name].arrayValue().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

@Composable
internal fun RulesPage(path: String) {
    val nav = LocalNav.current
    val edition = LocalEdition.current
    if (path.contains("vampire-tm") || path == "/rules" && edition?.sourceName?.contains("Vampire", true) == true) {
        Page {
            Kicker("Vampire: TM · V20")
            ShareHeading("Правила этой редакции готовятся")
            ShareButton({ nav.go("/handbook") }) { Text("Открыть справочник") }
        }
        return
    }
    val defaultBook = when {
        path.contains("2014") -> "2014"
        path.contains("2024") -> "2024"
        path.contains("cyberpunk") || edition?.sourceName?.contains("cyberpunk", true) == true -> "red"
        edition?.version == "2024" -> "2024"
        else -> "2014"
    }
    val book = defaultBook
    var query by rememberSaveable { mutableStateOf("") }
    val chapters = rememberRequest(book) {
        WireJson.parseToJsonElement(Res.readBytes("files/rules-$book.json").decodeToString()).jsonArray.map { it.jsonObject }
    }
    Page {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            mapOf("2014" to "D&D 2014", "2024" to "D&D 2024", "red" to "Cyberpunk RED").forEach { (id, name) ->
                ShareChip(book == id, {
                    query = ""
                    nav.go(when (id) {
                        "red" -> "/rules/cyberpunk/red"
                        "2024" -> "/rules/dnd5e/2024"
                        else -> "/rules/dnd5e/2014"
                    })
                }) { Text(name) }
            }
        }
        Loaded(chapters) { articles ->
            val selected = articles.singleOrNull() ?: articles.find { it.text("slug") == path.substringAfterLast('/') }
            if (selected == null) {
                SearchField(query, "Найти правило") { query = it }
                for (entry in articles.filter { it.toString().contains(query, ignoreCase = true) }) {
                    ShareTile(Modifier.fillMaxWidth(), onClick = { nav.go("/rules/dnd5e/2014/" + entry.text("slug")) }) {
                        ShareHeading(entry.text("title"))
                        ShareHint(entry.text("summary"))
                    }
                }
            } else {
                Display(selected.text("title"), 32f)
                selected["sections"].arrayValue().forEach { part ->
                    val section = part.jsonObject
                    ShareHeading(section.text("title"))
                    val lead = section.text("lead")
                    if (lead.isNotEmpty()) Text(lead, fontWeight = FontWeight.Medium)
                    (section.strings("paragraphs") + section.strings("text")).forEach { Text(it) }
                    section.strings("bullets").forEach { Text("•  $it") }
                    section["steps"].arrayValue().forEachIndexed { i, step ->
                        Text("${i + 1}. " + step.objectValue().text("title"), fontWeight = FontWeight.Bold)
                        Text(step.objectValue().text("text"))
                    }
                    val example = section["example"] as? JsonObject
                    if (example != null) ShareHint(example.text("title") + " · " + example.text("text"))
                    for (field in listOf("formula", "example", "note")) {
                        section.text(field).takeIf { it.isNotBlank() }?.let { ShareHint(it) }
                    }
                    HorizontalDivider(color = Share.colors.border)
                }
                if (book == "red") ShareHint("Неофициальные инструменты для Cyberpunk RED. Материалы R. Talsorian Games и её лицензиаров используются в рамках Homebrew Content Policy. Проект не одобрен и не поддерживается RTG.")
            }
        }
    }
}
