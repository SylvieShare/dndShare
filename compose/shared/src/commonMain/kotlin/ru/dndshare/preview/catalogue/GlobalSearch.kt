package ru.dndshare.preview.catalogue

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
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

@Composable
internal fun GlobalSearch(context: GameContext,close: () -> Unit) {
    val repo=LocalSpace.current.catalogue
    val nav=LocalNav.current
    val exact=context.sourceName=="DND5e" && context.version=="2014"
    val rules=rememberRequest(exact) { if (exact) ruleArticles("2014") else emptyList() }
    val revision by repo.revision.collectAsState()
    val local=rememberRequest(context.sourceId,revision) { repo.offline(context.sourceId) }
    var term by rememberSaveable(context.sourceVersionId) { mutableStateOf("") }
    val query=term.trim()
    val enough=query.length>=2
    val index=rememberRequest(context,revision,cache={ repo.cachedIndex(context.sourceVersionId) }) { repo.index(context) }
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
                it.nameEn.orEmpty(),it.iconImageUrl ?: categories[it.typeId]?.iconImageUrl ?: it.coverImageUrl,"item:"+it.typeId)
        }
        val suggestions=words.value.orEmpty().map {
            SearchOption(it.value,names[it.typeId] ?: "Словари","/handbook/dictionary/"+it.typeId+"/"+it.id,
                "Словарь",it.iconImageUrl,"word:"+it.typeId)
        }
        (articles+items+suggestions).groupedResults()
    }
    var selected by remember(query) { mutableStateOf<String?>(null) }
    val position = rows.indexOfFirst { it.link == selected }
    val showAll = enough && rows.any { it.groupKey.startsWith("item:") }
    val focus=remember { FocusRequester() }
    val scroll=rememberLazyListState()
    fun go(option: SearchOption) {
        close()
        nav.go(option.link)
    }
    fun openAll() {
        val query = term.trim()
        if (query.isBlank()) return
        val link = ListSelection.read("").route(null, context.sourceVersionId, query)
        close()
        if (link.length <= 1024) nav.go(link)
        else {
            nav.catalogueQuery = context.sourceVersionId to query
            nav.go("/search")
        }
    }
    fun submit() {
        // Enter may arrive before the next frame after a cursor or text change.
        val row = rows.firstOrNull { it.link == selected && term.trim() == query }
        if (row != null) go(row) else openAll()
    }
    LaunchedEffect(focus) { withFrameNanos {};focus.requestFocus() }
    LaunchedEffect(query,position,showAll) {
        if (position >= 0) scroll.animateScrollToItem(position + if (showAll) 1 else 0)
        else if (scroll.firstVisibleItemIndex != 0 || scroll.firstVisibleItemScrollOffset != 0) scroll.scrollToItem(0)
    }
    Column(Modifier.fillMaxWidth().imePadding(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        ShareField(term,{ term=it.take(120) },
            Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent {
                if (it.type!=KeyEventType.KeyDown) false
                else when {
                    it.key==Key.Escape -> { close();true }
                    it.key==Key.Enter || it.key==Key.NumPadEnter -> { submit();true }
                    it.key==Key.DirectionDown -> { selected=rows.moveSelection(selected,1);true }
                    it.key==Key.DirectionUp -> { selected=rows.moveSelection(selected,-1);true }
                    else -> false
                }
            },singleLine=true,keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
            keyboardActions=KeyboardActions(onSearch={ submit() }),placeholder={ Text("Поиск по справочнику") },
            leadingIcon={ Icon(painterResource(Res.drawable.lucide_search),null) },
            trailingIcon=if (term.isBlank()) null else ({
                ShareIconButton({ term="";focus.requestFocus() }) { Icon(painterResource(Res.drawable.lucide_x),"Очистить") }
            }))
        val pending = found.loading || words.loading || (exact && rules.loading)
        val incomplete = found.failure!=null || words.failure!=null || (exact && rules.failure!=null)
        if (!enough) ShareHint(if (exact) "От двух символов · правила, справочник и словари" else "От двух символов · справочник и словари")
        if (enough && pending) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (enough && incomplete) {
            ShareTextButton({
                if (found.failure!=null) found.retry()
                if (words.failure!=null) words.retry()
                if (rules.failure!=null) rules.retry()
            }) { Text("Загрузить недостающие результаты") }
        }
        if (enough && !pending && !incomplete && rows.isEmpty()) ShareHint("Ничего не найдено.")
        LazyColumn(Modifier.fillMaxWidth().heightIn(max=530.dp),state=scroll,verticalArrangement=Arrangement.spacedBy(5.dp)) {
            if (showAll) item(key="all") {
                ShareTextButton(::openAll,Modifier.fillMaxWidth()) { Text("Все совпадения в справочнике") }
            }
            itemsIndexed(rows,key={ _,row->row.link }) { i,row ->
                if (rows.getOrNull(i-1)?.groupKey!=row.groupKey) SectionHeading(row.group,rows.count { it.groupKey==row.groupKey })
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
