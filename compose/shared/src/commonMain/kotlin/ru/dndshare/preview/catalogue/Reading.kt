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

@Composable
internal fun ItemPage(repo: Catalogue, id: Long, local: Library?, index: Index?, revision: Int) {
    val service = LocalSpace.current.catalogueEdits
    val nav = LocalNav.current
    val source = LocalEdition.current?.sourceId
    var editing by remember { mutableStateOf(false) }
    val request = rememberRequest(id,local,revision,cache = { local?.entries?.get(id) }) {
        local?.takeUnless { source != null && repo.needsRefresh(source) }?.entries?.get(id) ?: repo.item(id)
    }
    Loaded(request) { item ->
        val spell=item.typeId==5L && LocalEdition.current?.sourceName=="DND5e"
        val compact=LocalWindow.current==ShareWindow.Phone
        Page(horizontal=if (compact && spell) 12.dp else 16.dp+Share.sizes.page) {
            val artwork = item.coverImageUrl ?: item.iconImageUrl
            val category = (index?.types ?: local?.metadata?.types).orEmpty().find { it.id == item.typeId }
                ?: ItemType(item.typeId,"Запись справочника")
            if (editing) ItemEditor(category,item,index,local,{ editing=false }) { saved ->
                editing=false
                if (saved==null) nav.back() else request.retry()
            }
            if (spell) {
                SpellDetails(repo,item,category,local,if (service.canEdit(item)) ({ editing=true }) else null)
                return@Page
            }
            if (artwork != null) HandbookArtwork(artwork, item.name, Modifier.size(132.dp))
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Display(item.name,32f) }
                if (service.canEdit(item)) ShareIconButton({ editing=true }) {
                    Icon(org.jetbrains.compose.resources.painterResource(Res.drawable.lucide_pencil),"Изменить запись")
                }
            }
            item.nameEn?.let { ShareHint(it) }
            if (item.contentSources.isNotEmpty()) Kicker(item.contentSources.joinToString(" · ") { it.name })
            val schema = (index?.types ?: local?.metadata?.types).orEmpty().find { it.id == item.typeId }?.fields
            if (schema is JsonArray && schema.isNotEmpty()) {
                EntryDetails(repo, local, item, schema)
                return@Page
            }
            val fields = mapOf("level" to "Уровень", "school" to "Школа", "time" to "Время",
                "range" to "Дистанция", "duration" to "Длительность", "weight" to "Вес", "price" to "Цена",
                "speed" to "Скорость", "size" to "Размер", "rarity" to "Редкость", "source" to "Источник")
            for ((key, name) in fields) {
                val raw = item.data[key]
                val value = if (raw is JsonObject) raw.label() else item.data.text(key)
                if (value.isNotBlank()) ShareValueRow(name, plain(value))
            }
            val descriptions = listOf("desc", "description", "text", "higher_levels", "special", "notes")
                .map { item.data.text(it) }.filter { it.isNotBlank() }.distinct()
            for (paragraph in descriptions) RichDescription(paragraph)
            if (descriptions.isEmpty()) ShareHint("Текстовое описание отсутствует.")
        }
    }
}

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
