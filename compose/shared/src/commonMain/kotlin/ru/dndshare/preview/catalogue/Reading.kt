package ru.dndshare.preview.catalogue

import ru.dndshare.preview.*

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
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
    val book = rulesBook(path)
    val handbook = LocalEdition.current.handbookForRules(path)
    if (book == null) {
        RulesUnavailable(unavailableEdition(path),handbook)
        return
    }
    val chapters = rememberRequest(book) { ruleArticles(book.file) }
    Loaded(chapters) { articles ->
        key(book) {
            if (book == RulesBook.Classic) RuleReader(articles,path)
            else articles.firstOrNull()?.let { QuickRulesReader(it,path,book,handbook) }
        }
    }
}

@Composable
private fun RulesUnavailable(edition: String,handbook: String) {
    val nav=LocalNav.current
    BoxWithConstraints(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
        val compact=maxWidth<=480.dp
        val titleSize=if (compact) 32.sp else 42.sp
        val button=if (compact) Modifier.fillMaxWidth() else Modifier
        Column(Modifier.widthIn(max=660.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp,32.dp)) {
            ShareTile(Modifier.fillMaxWidth(),framed=true,padding=PaddingValues(if (compact) 28.dp else 48.dp)) {
                Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,
                    verticalArrangement=Arrangement.spacedBy(16.dp)) {
                    Icon(painterResource(Res.drawable.lucide_book_open_check),null,Modifier.size(68.dp)
                        .background(Share.colors.selection,MaterialTheme.shapes.large).padding(17.dp),tint=Share.colors.highlight)
                    Text(edition.uppercase(),color=Share.colors.highlight,fontSize=12.sp,
                        fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
                    Text("Правила этой редакции готовятся",style=MaterialTheme.typography.displayLarge,
                        fontSize=titleSize,lineHeight=titleSize,textAlign=TextAlign.Center)
                    Text("Для этой редакции пока нет памятки. Материалы других редакций могут отличаться.",
                        style=MaterialTheme.typography.displayLarge,fontSize=18.sp,lineHeight=28.sp,
                        color=Share.colors.secondary,textAlign=TextAlign.Center)
                    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp,Alignment.CenterHorizontally),
                        verticalArrangement=Arrangement.spacedBy(10.dp)) {
                        ShareButton({ nav.go(handbook) },button) { Text("Открыть справочник") }
                        ShareSecondaryButton({ nav.go("/") },button) { Text("На главную") }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickRulesReader(article:JsonObject,path:String,book:RulesBook,handbook:String) {
    val red = book == RulesBook.Red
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
                    Kicker(if (red) "Cyberpunk RED · Core" else "D&D 5e · 2024")
                    if (red) Text(article.text("title"),fontWeight=FontWeight.Bold,fontSize=30.sp,lineHeight=36.sp)
                    else Display(article.text("title"),32f)
                    Text(if (red) "Основные действия и порядок расчётов. Частные условия сверяйте с карточкой предмета и указанной страницей основной книги."
                        else "Краткая памятка по изменениям. Точные условия способностей, предметов и заклинаний находятся в их карточках справочника.")
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        for(section in sections) ShareTextButton({nav.go(book.root+"#"+section.text("id"))}) {
                            Text(section.text("title"))
                        }
                    }
                }
            }
            items(sections) { section ->
                Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    if (red) Text(section.text("title"),fontSize=22.sp,lineHeight=28.sp,fontWeight=FontWeight.Bold)
                    else Display(section.text("title"),24f)
                    RuleSection(section,plain=red)
                }
            }
            item {
                Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    if (red) ShareHint("Неофициальные инструменты для Cyberpunk RED. Материалы R. Talsorian Games и её лицензиаров используются в рамках Homebrew Content Policy. Проект не одобрен и не поддерживается RTG.")
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        if (red) ShareButton({ nav.go("/chars/new/cyberpunk-red") }) { Text("Создать персонажа") }
                        ShareTextButton({ nav.go(handbook) }) { Text("Открыть справочник") }
                        if (red) ShareTextButton({ uri.openUri("https://rtalsoriangames.com/homebrew-content-policy/") }) {
                            Text("Условия издателя")
                        } else ShareTextButton({ uri.openUri("https://www.dndbeyond.com/posts/1810-updates-in-the-players-handbook-2024") }) {
                            Text("Официальный обзор изменений")
                        }
                        ShareTextButton({ nav.go(RulesBook.Classic.root) }) { Text("Правила 2014") }
                        if (red) ShareTextButton({ nav.go(RulesBook.Revised.root) }) { Text("Правила 2024") }
                    }
                }
            }
        }
    }
}
