package ru.dndshare.preview.catalogue

import ru.dndshare.preview.*

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal suspend fun ruleArticles(book: String) =
    WireJson.parseToJsonElement(Res.readBytes("files/rules-$book.json").decodeToString()).jsonArray.map { it.jsonObject }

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
    val chapters = rememberRequest(book) {
        ruleArticles(book)
    }
    if (book == "2014") {
        Loaded(chapters) { articles -> RuleReader(articles, path) }
        return
    }
    Loaded(chapters) { articles ->
        if(book=="2024") articles.firstOrNull()?.let { ChangesReader(it,path) }
        else Page {
            val selected = articles.firstOrNull() ?: return@Page
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                mapOf("2014" to "D&D 2014", "2024" to "D&D 2024", "red" to "Cyberpunk RED").forEach { (id, name) ->
                    ShareChip(book == id, {
                        nav.go(when (id) {
                            "red" -> "/rules/cyberpunk/red"
                            "2024" -> "/rules/dnd5e/2024"
                            else -> "/rules/dnd5e/2014"
                        })
                    }) { Text(name) }
                }
            }
            Display(selected.text("title"), 32f)
            selected["sections"].arrayValue().forEach { part ->
                val section = part.jsonObject
                ShareHeading(section.text("title"))
                RuleSection(section)
                HorizontalDivider(color = Share.colors.border)
            }
            if (book == "red") ShareHint("Неофициальные инструменты для Cyberpunk RED. Материалы R. Talsorian Games и её лицензиаров используются в рамках Homebrew Content Policy. Проект не одобрен и не поддерживается RTG.")
        }
    }
}

@Composable
private fun ChangesReader(article:JsonObject,path:String) {
    val nav=LocalNav.current
    val uri=LocalUriHandler.current
    val sections=article["sections"].arrayValue().filterIsInstance<JsonObject>()
    val scroll=rememberLazyListState()
    LaunchedEffect(path,sections) {
        val target=path.substringAfter('#',"")
        val index=sections.indexOfFirst { it.text("id")==target }
        if(index>=0 && target.isNotBlank()) scroll.scrollToItem(index+1)
    }
    Box(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter) {
        LazyColumn(Modifier.widthIn(max=960.dp).fillMaxWidth(),state=scroll,
            verticalArrangement=Arrangement.spacedBy(24.dp),contentPadding=PaddingValues(16.dp)) {
            item {
                Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    Kicker("D&D 5e · 2024")
                    Display(article.text("title"),32f)
                    Text("Краткая памятка по изменениям. Точные условия способностей, предметов и заклинаний находятся в их карточках справочника.")
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        for(section in sections) ShareTextButton({nav.go("/rules/dnd5e/2024#"+section.text("id"))}) {
                            Text(section.text("title"))
                        }
                    }
                }
            }
            items(sections) { section ->
                Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    ShareHeading(section.text("title"))
                    RuleSection(section)
                }
            }
            item {
                FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    ShareTextButton({nav.go("/handbook")}) { Text("Открыть справочник") }
                    ShareTextButton({uri.openUri("https://www.dndbeyond.com/posts/1810-updates-in-the-players-handbook-2024")}) {
                        Text("Официальный обзор изменений")
                    }
                    ShareTextButton({nav.go("/rules/dnd5e/2014")}) { Text("Правила 2014") }
                }
            }
        }
    }
}
