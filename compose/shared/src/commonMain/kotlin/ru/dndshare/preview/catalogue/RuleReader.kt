package ru.dndshare.preview.catalogue

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

private const val base = "/rules/dnd5e/2014"
private fun JsonObject.address() = base + "/" + text("slug")

@Composable
private fun ArticleContents(rows: List<JsonObject>, selected: JsonObject?, wide: Boolean) {
    val nav = LocalNav.current
    val handbook = LocalEdition.current.handbookForRules(base)
    val space = if (wide) Modifier.width(236.dp).fillMaxHeight().verticalScroll(rememberScrollState()) else Modifier.fillMaxWidth()
    Column(space.background(Share.colors.surface).padding(horizontal = 13.dp, vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { nav.go(base) }
            .padding(vertical = 9.dp, horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Icon(painterResource(Res.drawable.lucide_book_open_check), null, Modifier.size(18.dp), tint = Share.colors.accent)
            Box(Modifier.weight(1f)) { Display("Как играть", 17f) }
            ShareHint("2014")
        }
        HorizontalDivider(color = Share.colors.border)
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            rows.forEach { row ->
                val active = row == selected
                Text(row.text("order") + "   " + row.text("shortTitle"),
                    (if (wide) Modifier.fillMaxWidth() else Modifier)
                        .background(if (active) Share.colors.selection else Color.Transparent, RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button) { if (!active) nav.go(row.address()) }
                        .padding(vertical = 8.dp, horizontal = 8.dp), fontSize = if (wide) 12.sp else 11.sp, lineHeight = 16.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
        if (wide) {
            Spacer(Modifier.weight(1f))
            ShareTextButton({ nav.go(handbook) }) { Text("Открыть справочник") }
        }
    }
}

@Composable
private fun ReadingText(text: String, lead: Boolean = false) {
    if (text.isBlank()) return
    Text(text, style = MaterialTheme.typography.displayLarge.copy(
        fontSize = if (lead) 21.sp else 18.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium),
        color = Share.colors.text)
}

@Composable
internal fun RuleReader(articles: List<JsonObject>, path: String) {
    val wide = LocalWindow.current == ShareWindow.Desktop
    val phone = LocalWindow.current == ShareWindow.Phone
    val nav = LocalNav.current
    val selected = articles.indexOfFirst { it.address() == path.substringBefore('#') }
    val article = articles.getOrNull(selected)
    val sections = article?.get("sections").arrayValue().filterIsInstance<JsonObject>()
    val scroll = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(path) {
        val anchor = path.substringAfter('#', "")
        val index = sections.indexOfFirst { it.text("id") == anchor && anchor.isNotEmpty() }
        if (index >= 0) scroll.scrollToItem(index + if (wide) 1 else 2)
    }
    val inset = if (wide) 72.dp else if (phone) 14.dp else 42.dp
    Row(Modifier.fillMaxSize()) {
        if (wide) ArticleContents(articles, article, true)
        LazyColumn(state = scroll, modifier = Modifier.weight(1f).fillMaxHeight(),
            contentPadding = PaddingValues(bottom = 54.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (!wide) item { ArticleContents(articles, article, false) }
            if (article == null) {
                item {
                    RuleIndex(articles, path, Modifier.widthIn(max = 1120.dp).fillMaxWidth().padding(inset))
                }
            } else {
                item {
                    Column(Modifier.widthIn(max = 1120.dp).fillMaxWidth().padding(horizontal = inset)
                        .padding(top = if (wide) 50.dp else 28.dp, bottom = 38.dp),
                        verticalArrangement = Arrangement.spacedBy(if (phone) 16.dp else 24.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Kicker("D&D 5e · 2014", 11)
                            Kicker(article.text("readingMinutes") + " мин", 11)
                        }
                        HorizontalDivider(color = Share.colors.border)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Icon(painterResource(Res.drawable.lucide_book_open_check), null,
                                Modifier.size(if (phone) 48.dp else 70.dp).background(Share.colors.selection,
                                    MaterialTheme.shapes.medium).padding(if (phone) 10.dp else 17.dp), tint = Share.colors.accent)
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Kicker("Раздел " + article.text("order") + " из " + articles.size, 10)
                                Display(article.text("title"), if (wide) 54f else if (phone) 32f else 42f)
                            }
                        }
                        ReadingText(article.text("summary"), lead = true)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            sections.forEachIndexed { index, section ->
                                Text(section.text("title"), Modifier.background(Share.colors.surface, MaterialTheme.shapes.small)
                                    .clickable(role = Role.Button) {
                                        scope.launch { scroll.animateScrollToItem(index + if (wide) 1 else 2) }
                                    }.padding(horizontal = 9.dp, vertical = 7.dp),
                                    fontSize = 11.sp, lineHeight = 14.sp, color = Share.colors.secondary)
                            }
                        }
                    }
                }
                items(sections) { section ->
                    Column(Modifier.widthIn(max = 1120.dp).fillMaxWidth().padding(horizontal = inset)
                        .padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Display(section.text("title"), if (phone) 23f else 29f)
                        RuleSection(section)
                    }
                }
                item {
                    FlowRow(Modifier.widthIn(max = 1120.dp).fillMaxWidth().padding(horizontal = inset),
                        horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        articles.getOrNull(selected - 1)?.let { previous ->
                            ShareSecondaryButton({ nav.go(previous.address()) }) { ReadingArrow(true);Spacer(Modifier.width(6.dp));Text(previous.text("shortTitle")) }
                        }
                        articles.getOrNull(selected + 1)?.let { next ->
                            ShareButton({ nav.go(next.address()) }) { Text(next.text("shortTitle"));Spacer(Modifier.width(6.dp));ReadingArrow() }
                        }
                    }
                }
            }
            item(key="srd-license") { RulesLicense(inset) }
        }
    }
}

@Composable
private fun RulesLicense(inset: androidx.compose.ui.unit.Dp) {
    val uri = LocalUriHandler.current
    Column(Modifier.widthIn(max=1120.dp).fillMaxWidth().padding(horizontal=inset,vertical=20.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp)) {
        HorizontalDivider(color=Share.colors.border)
        ShareHeading("Источник и лицензия")
        ShareHint("Русский текст этого раздела — краткая неофициальная адаптация правил для интерфейса DnD Share. При споре сверяйтесь с SRD 5.1.")
        ShareHint("This work includes material taken from the System Reference Document 5.1 (“SRD 5.1”) by Wizards of the Coast LLC and available at dnd.wizards.com/resources/systems-reference-document. The SRD 5.1 is licensed under the Creative Commons Attribution 4.0 International License.")
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            ShareTextButton({ uri.openUri("https://media.dndbeyond.com/compendium-images/srd/5.1/SRD_CC_v5.1.pdf") }) { Text("SRD 5.1 · PDF") }
            ShareTextButton({ uri.openUri("https://dnd.wizards.com/resources/systems-reference-document") }) { Text("Wizards of the Coast") }
            ShareTextButton({ uri.openUri("https://creativecommons.org/licenses/by/4.0/legalcode") }) { Text("CC BY 4.0") }
        }
    }
}

@Composable
private fun RuleIndex(articles: List<JsonObject>, path: String, modifier: Modifier) {
    var query by rememberSaveable { mutableStateOf("") }
    val nav = LocalNav.current
    val rows = remember(articles,query) { rankedRules(articles,query) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (path.startsWith("$base/")) ShareHint("Такой раздел не найден. Ниже — все доступные правила редакции 2014.")
        Kicker("Помощник игрока")
        Display("Как играть в D&D", 38f)
        ReadingText("Короткие ответы на частые вопросы за столом. Начните с основ или найдите правило для ситуации в игре.")
        SearchField(query, "Например, что можно сделать в свой ход") { query = it }
        if (rows.isEmpty()) ShareHint("Ничего не найдено. Попробуйте «ход», «хиты» или «концентрация».")
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = when {
                maxWidth >= 860.dp -> 3
                maxWidth >= 570.dp -> 2
                else -> 1
            }
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                for (line in rows.chunked(columns)) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    for (match in line) {
                        val entry = match.article
                        val number = articles.indexOf(entry) + 1
                        val symbol = when (number) {
                            2 -> Res.drawable.lucide_users
                            3 -> Res.drawable.lucide_dices
                            4 -> Res.drawable.lucide_footprints
                            5 -> Res.drawable.lucide_swords
                            6 -> Res.drawable.lucide_heart
                            else -> Res.drawable.lucide_book_open
                        }
                        ShareTile(Modifier.weight(1f).fillMaxHeight().heightIn(min = 194.dp),
                            onClick = { nav.go(match.address) }, padding = PaddingValues(18.dp), gap = 12.dp) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Icon(painterResource(symbol), null, Modifier.size(40.dp)
                                    .background(Share.colors.selection, MaterialTheme.shapes.medium).padding(10.dp),
                                    tint = Share.colors.highlight)
                                Kicker(number.toString().padStart(2, '0'), 11)
                            }
                            Display(entry.text("shortTitle"), 24f)
                            match.section?.let { Text(it.text("title"),color=Share.colors.highlight) }
                            ShareHint(entry.text("summary"))
                            Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                                Kicker(entry.text("readingMinutes") + " мин", 10)
                                ReadingArrow()
                            }
                        }
                    }
                    repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
internal fun RuleSection(section: JsonObject,plain: Boolean = false) {
    ReadingText(section.text("lead"))
    RuleExample(section)
    for (field in listOf("paragraphs", "text")) {
        section[field].arrayValue().filterIsInstance<JsonPrimitive>().forEach {
            if (plain) Text(it.content,fontSize=16.sp,lineHeight=27.sp,fontWeight=FontWeight.Normal)
            else ReadingText(it.content)
        }
        section.text(field).takeIf { it.isNotBlank() }?.let { ReadingText(it) }
    }
    section["bullets"].arrayValue().filterIsInstance<JsonPrimitive>().forEach { ReadingText("•  " + it.content) }
    section["steps"].arrayValue().forEachIndexed { index, step ->
        Text("${index + 1}. " + step.objectValue().text("title"), fontWeight = FontWeight.Bold)
        ReadingText(step.objectValue().text("text"))
    }
    (section["example"] as? JsonObject)?.let { example ->
        ShareTile(Modifier.fillMaxWidth()) {
            ShareHeading(example.text("title"))
            ReadingText(example.text("text"))
        }
    }
    section.text("formula").takeIf(String::isNotBlank)?.let {
        ShareTile(Modifier.fillMaxWidth()) { Text(it, color = Share.colors.warning, fontWeight = FontWeight.Bold) }
    }
    section.text("example").takeIf(String::isNotBlank)?.let { ReadingText(it) }
    section.text("note").takeIf(String::isNotBlank)?.let {
        ShareTile(Modifier.fillMaxWidth()) {
            Kicker("Запомни")
            Text(it)
        }
    }
}
