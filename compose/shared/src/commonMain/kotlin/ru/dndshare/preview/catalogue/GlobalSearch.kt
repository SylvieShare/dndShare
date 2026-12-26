package ru.dndshare.preview.catalogue

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal data class SearchOption(val title: String,val group: String,val link: String,val detail: String="",val icon: String?=null)

private fun String.normalized() = lowercase().replace('ё','е').trim().replace(Regex("\\s+")," ")

/** Same weights and tie order as the web handbook. A matching section wins over a general chapter. */
internal fun searchRules(articles: List<JsonObject>,input: String): List<SearchOption> {
    val term=input.normalized()
    if (term.isBlank()) return emptyList()
    val words=term.split(" ")
    return articles.mapNotNull { article ->
        fun terms(name: String) = article[name].arrayValue().joinToString(" ") { it.jsonPrimitive.content }.normalized()
        val title=(article.text("title")+" "+article.text("shortTitle")).normalized()
        val questions=terms("questions")
        val haystack=listOf(title,article.text("summary"),terms("keywords"),questions).joinToString(" ").normalized()
        val generic=if (words.all { it in haystack }) (if (term in questions) 100 else 0)+
            (if (term in title) 50 else 0)+(if (term in haystack) 20 else 0)+words.count { it in title } else -1
        val target=article["sections"].arrayValue().filterIsInstance<JsonObject>().mapNotNull { part ->
            val text=part.text("title").normalized()
            if (words.any { it !in text }) null else part to ((when {
                term==text -> 220
                term in text -> 180
                else -> 140
            }) + words.size)
        }.maxByOrNull { it.second }
        if (target==null && generic<0) return@mapNotNull null
        val part=target?.takeIf { it.second>generic }?.first
        val path="/rules/dnd5e/2014/"+article.text("slug")+(part?.let { "#"+it.text("id") }.orEmpty())
        val result=SearchOption(part?.text("title") ?: article.text("title"),"Правила",path,
            if (part==null) "D&D 5e · 2014" else article.text("shortTitle")+" · 2014")
        Triple(maxOf(generic,target?.second ?: -1),article["order"].number(),result)
    }.sortedWith(compareByDescending<Triple<Int,Int,SearchOption>> { it.first }.thenBy { it.second })
        .take(4).map { it.third }
}

@Composable
internal fun GlobalSearch(context: GameContext,close: () -> Unit) {
    val repo=LocalSpace.current.catalogue
    val nav=LocalNav.current
    val exact=context.sourceName=="DND5e" && context.version=="2014"
    val rules=rememberRequest(exact) { if (exact) ruleArticles("2014") else emptyList() }
    val local=rememberRequest(context.sourceId) { repo.offline(context.sourceId) }
    var term by rememberSaveable(context.sourceVersionId) { mutableStateOf("") }
    val query=term.trim()
    val enough=query.length>=2
    val index=rememberRequest(context,cache={ repo.cachedIndex(context.sourceVersionId) }) { repo.index(context) }
    val library=local.value?.takeUnless { repo.needsRefresh(context.sourceId) }
    val articles=remember(rules.value,query) { if (enough) searchRules(rules.value.orEmpty(),query) else emptyList() }
    val found=rememberRequest(context,query,library) {
        if (!enough) return@rememberRequest emptyList<CatalogueItem>()
        delay(250)
        library?.filter(context.sourceVersionId,null,query)?.take(8) ?: repo.page(context,null,query,null,0,8)
    }
    val words=rememberRequest(context,query,library) {
        if (!enough) return@rememberRequest emptyList<Suggest>()
        delay(250)
        library?.metadata?.suggests?.values?.asSequence()?.flatten()?.filter { it.matchesSearch(query) }
            ?.take(8)?.toList() ?: repo.searchWords(context,query)
    }
    val rows=remember(articles,found.value,words.value,index.value,library) {
        val categories=(index.value?.types ?: library?.metadata?.types).orEmpty().associateBy { it.id }
        val names=(index.value?.dictionaries ?: library?.metadata?.suggestTypes).orEmpty().associate { it.id to it.name }
        val items=found.value.orEmpty().filterNot { it.hidden }.map {
            SearchOption(it.name,categories[it.typeId]?.name ?: "Справочник",itemAddress(it.id,context.sourceVersionId),
                it.nameEn.orEmpty(),it.iconImageUrl ?: categories[it.typeId]?.iconImageUrl ?: it.coverImageUrl)
        }
        val suggestions=words.value.orEmpty().map {
            SearchOption(it.value,names[it.typeId] ?: "Словари","/handbook/dictionary/"+it.typeId+"/"+it.id,
                "Словарь",it.iconImageUrl)
        }
        (articles+items+suggestions).distinctBy { it.link }.groupBy { it.group }.values.flatten()
    }
    var position by remember(query) { mutableIntStateOf(-1) }
    val focus=remember { FocusRequester() }
    val scroll=rememberLazyListState()
    fun go(option: SearchOption) {
        close()
        nav.go(option.link)
    }
    LaunchedEffect(focus) { withFrameNanos {};focus.requestFocus() }
    LaunchedEffect(position,rows) { if (position in rows.indices) scroll.animateScrollToItem(position + if (found.value.orEmpty().isEmpty()) 0 else 1) }
    Column(Modifier.fillMaxWidth().imePadding(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        ShareField(term,{ term=it.take(120) },
            Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent {
                if (it.type!=KeyEventType.KeyDown) false
                else when {
                    it.key==Key.Escape -> { close();true }
                    rows.isEmpty() -> false
                    it.key==Key.DirectionDown -> { position=(position+1)%rows.size;true }
                    it.key==Key.DirectionUp -> { position=if (position<=0) rows.lastIndex else position-1;true }
                    it.key==Key.Enter || it.key==Key.NumPadEnter -> { go(rows.getOrElse(position) { rows.first() });true }
                    else -> false
                }
            },singleLine=true,placeholder={ Text("Поиск по справочнику") },
            leadingIcon={ Icon(painterResource(Res.drawable.lucide_search),null) },
            trailingIcon=if (term.isBlank()) null else ({
                ShareIconButton({ term="";focus.requestFocus() }) { Icon(painterResource(Res.drawable.lucide_x),"Очистить") }
            }))
        val pending = found.loading || words.loading
        if (!enough) ShareHint(if (exact) "От двух символов · правила, справочник и словари" else "От двух символов · справочник и словари")
        if (enough && pending) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (enough && (found.failure!=null || words.failure!=null)) {
            ShareTextButton({ found.retry();words.retry() }) { Text("Загрузить недостающие результаты") }
        }
        if (enough && !pending && rows.isEmpty()) ShareHint("Ничего не найдено.")
        LazyColumn(Modifier.fillMaxWidth().heightIn(max=530.dp),state=scroll,verticalArrangement=Arrangement.spacedBy(5.dp)) {
            if (enough && found.value.orEmpty().isNotEmpty()) item(key="all") {
                ShareTextButton({
                    val link = ListSelection.read("").route(null, context.sourceVersionId, query)
                    close()
                    if (link.length <= 1024) nav.go(link)
                    else {
                        nav.catalogueQuery = context.sourceVersionId to query
                        nav.go("/search")
                    }
                },Modifier.fillMaxWidth()) { Text("Все совпадения в справочнике") }
            }
            itemsIndexed(rows,key={ _,row->row.link }) { i,row ->
                if (rows.getOrNull(i-1)?.group!=row.group) SectionHeading(row.group,rows.count { it.group==row.group })
                ShareTile(Modifier.fillMaxWidth(),selected=position==i,onClick={ go(row) },padding=PaddingValues(10.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        if (row.link.startsWith("/rules")) Icon(painterResource(Res.drawable.lucide_book_open_check),null,
                            Modifier.size(36.dp),tint=Share.colors.highlight)
                        else HandbookArtwork(row.icon,row.title,Modifier.size(36.dp))
                        Column(Modifier.weight(1f)) {
                            ShareTitle(row.title,fontWeight=FontWeight.Bold)
                            if (row.detail.isNotBlank()) ShareHint(row.detail)
                        }
                    }
                }
            }
        }
    }
}
