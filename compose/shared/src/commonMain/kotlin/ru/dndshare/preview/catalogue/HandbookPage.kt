package ru.dndshare.preview.catalogue

import ru.dndshare.preview.*

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.resources.*
import org.jetbrains.compose.resources.painterResource
import ru.sylvieshare.ui.*

@Composable
internal fun HandbookPage(context: GameContext, path: String) {
    val space = LocalSpace.current
    val repo = space.catalogue
    val updated by repo.revision.collectAsState()
    val localOnly=LocalOffline.current
    val index = rememberRequest(repo, context, updated, cache = { if (localOnly) null else repo.localIndex(context) }) {
        repo.handbookIndex(context,localOnly)
    }
    val id = path.substringAfterLast('/').toLongOrNull()
    val action = rememberAction()
    var offline by remember(repo,context.sourceId) { mutableStateOf<Library?>(null) }
    var checked by remember(repo,context.sourceId) { mutableStateOf(space.user==null) }
    var received by remember { mutableIntStateOf(0) }
    LaunchedEffect(repo, context, updated) {
        try { offline = withContext(Dispatchers.Default) { repo.offline(context.sourceId) } }
        catch (e: Exception) { action.error = e.explanation() }
        checked=true
    }
    val download: @Composable () -> Unit = {
        if (space.user != null) ShareTextButton({
                action.run {
                    received = 0
                    offline = withContext(Dispatchers.Default) { repo.sync(context.sourceId) { received = it } }
                    index.retry()
                }
            }, enabled = !action.busy) {
                Text(when {
                    action.busy -> "Загружено · $received"
                    offline != null -> "Обновить · ${offline?.entries?.size}"
                    else -> "Скачать офлайн"
                })
            }
    }
    val collection=path.startsWith("/handbook/objects/") || path.startsWith("/handbook/item/") || path=="/search"
    val side=if (collection) 0.dp else Share.sizes.page
    Column(Modifier.fillMaxSize().padding(horizontal = side), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Feedback(action)
        if (repo.needsRefresh(context.sourceId)) ShareHint("Изменения сохранены. Обновите загруженный справочник, когда появится связь.")
        when {
            path==DictionaryRoot || path.startsWith("$DictionaryRoot/") ->
                DictionaryWorkspace(context.sourceId,index,updated,path)
            // A null library before the first disk read is not a cache miss. Keep the
            // existing collection mounted during later background refreshes.
            collection && !checked -> ShareSkeleton(Modifier.fillMaxWidth().height(160.dp))
            path.startsWith("/handbook/item/") && id != null -> ItemPage(repo,id,offline,index.value,updated)
            path.startsWith("/handbook/objects/") && id!=null && index.value?.types?.none { it.id==id }==true ->
                ForeignCollection(context,id,repo)
            collection && localOnly && offline==null -> ShareHint("Справочник пока не сохранён на устройстве.",Modifier.padding(16.dp))
            path == "/search" || path.startsWith("/handbook/objects/") ->
                CatalogueWorkspace(context,repo,index.value,id,offline,updated,index.loading)
            else -> Loaded(index) { data -> Landing(data, context, repo, download) }
        }
    }
}

internal fun collectionGroups(types: List<ItemType>): List<Pair<String, List<ItemType>>> {
    val visible = types.filter { it.id !in setOf(16L, 17L) && (it.id != 18L || it.countItems > 0) }
    val (features, hierarchy) = visible.partition { it.id in setOf(3L, 4L, 7L, 18L) }
    val nodes = hierarchy.associateBy { it.id }
    val children = hierarchy.groupBy { it.parentTypeId }
    val independent = mutableListOf<ItemType>()
    val families = mutableListOf<Pair<String, List<ItemType>>>()
    val seen = mutableSetOf<Long>()
    for (root in hierarchy.filter { it.parentTypeId !in nodes.keys }) {
        val members = mutableListOf<ItemType>()
        fun walk(node: ItemType) {
            if (!seen.add(node.id)) return
            members.add(node)
            children[node.id].orEmpty().forEach(::walk)
        }
        walk(root)
        if (members.size > 1) families.add(root.name to members) else independent.add(root)
    }
    independent.addAll(hierarchy.filterNot { it.id in seen })
    return listOf("Основные разделы" to independent, "Способности и черты" to features)
        .filter { it.second.isNotEmpty() } + families
}

@Composable
private fun rememberBookSelection(context: GameContext, index: Index?, repo: Catalogue): Request<Set<Long>> {
    val prior = LocalSpace.current.priorPreferences
    val available = remember(index?.books) { index?.books?.mapTo(linkedSetOf()) { it.id } }
    return rememberRequest(repo, context.sourceVersionId, available, prior) {
        repo.selectedBooks(context.sourceVersionId, available, prior)
    }
}

@Composable
private fun Landing(index: Index, context: GameContext, repo: Catalogue, download: @Composable () -> Unit) {
    val nav = LocalNav.current
    val groups = remember(index) { collectionGroups(index.types) }
    val books = rememberBookSelection(context, index, repo)
    BoxWithConstraints(Modifier.widthIn(max = 1360.dp).fillMaxHeight()) {
        val columns = when (Share.sizes.window(maxWidth)) {
            ShareWindow.Phone -> 1
            ShareWindow.Tablet -> 2
            ShareWindow.Desktop -> 3
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns), contentPadding = PaddingValues(top = 20.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (columns == 3) item(span = { GridItemSpan(maxLineSpan) }) { ShareHeading("Справочник") }
            for ((group, rows) in groups) {
                item(span = { GridItemSpan(maxLineSpan) }) { SectionHeading(group, rows.size) }
                items(rows, key = { "type" + it.id }) { type ->
                    val parent = rows.find { it.id == type.parentTypeId }?.name
                    val children = rows.filter { it.parentTypeId == type.id }.joinToString(" · ") { it.name }
                    CollectionTile(type, parent, children) {
                        val base = ListSelection.read("").copy(books = books.value.orEmpty())
                        val link = base.route(type.id, context.sourceVersionId, "")
                        nav.go(if (link.length <= 1024) link else "/handbook/objects/" + type.id)
                    }
                }
            }
            if (index.dictionaries.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                SectionHeading("Словари", index.dictionaries.size)
            }
            items(index.dictionaries, key = { "dict" + it.id }) { dict ->
                DictionaryTypeRow(dict) { nav.go("$DictionaryRoot/"+dict.id) }
            }
            item(span = { GridItemSpan(maxLineSpan) }) { download() }
        }
    }
}

internal fun recordNoun(count: Int): String = when {
    count % 100 in 11..14 -> "записей"
    count % 10 == 1 -> "запись"
    count % 10 in 2..4 -> "записи"
    else -> "записей"
}

@Composable
private fun CollectionTile(type: ItemType, parent: String?, children: String, open: () -> Unit) {
    val color = type.color?.removePrefix("#")?.takeIf { it.length == 6 }?.toLongOrNull(16)
        ?.let { Color(0xff000000L or it) } ?: Share.colors.highlight
    ShareTile(Modifier.fillMaxWidth(), onClick = open, framed = true, padding = PaddingValues(0.dp)) {
        Box(Modifier.fillMaxWidth().heightIn(min = 160.dp)
            .background(Brush.linearGradient(listOf(Color.Transparent, color.copy(alpha = .09f)))))
        {
            val hasArt = !type.iconImageUrl.isNullOrBlank()
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, top = 16.dp, bottom = 16.dp,
                end = if (hasArt) 104.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (parent != null) ShareHint("Раздел «$parent»") else if (children.isNotEmpty()) ShareHint("Основной каталог")
                Display(type.name, 23f)
                if (!type.description.isNullOrBlank()) Text(plain(type.description.orEmpty()),
                    Modifier.fillMaxWidth(),
                    maxLines = 3, overflow = TextOverflow.Ellipsis, color = Share.colors.secondary, fontSize = 13.sp, lineHeight = 18.sp)
                if (children.isNotEmpty()) ShareHint("Подразделы · $children")
                Spacer(Modifier.height(40.dp))
            }
            Row(Modifier.align(Alignment.BottomStart).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(type.countItems.toString(), Modifier.alignByBaseline(), color = color, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                Text(recordNoun(type.countItems), Modifier.alignByBaseline(), fontSize = 11.sp, color = Share.colors.secondary)
            }
            if (!type.iconImageUrl.isNullOrBlank()) HandbookArtwork(type.iconImageUrl, type.name,
                Modifier.align(Alignment.CenterEnd).padding(end = 16.dp).size(96.dp))
        }
    }
}

@Composable
internal fun Collection(context: GameContext, repo: Catalogue, index: Index?, type: Long?, local: Library?,
                        selected:Long?,loadingIndex:Boolean,open:(Long,String,ListSelection)->Unit) {
    val nav = LocalNav.current
    var term by rememberSaveable { mutableStateOf(linkArgument(nav.current,"q").orEmpty()) }
    if (type == null) {
        val requested = nav.catalogueQuery
        LaunchedEffect(requested) {
            if (requested != null) {
                if (requested.first == context.sourceVersionId) term = requested.second
                nav.catalogueQuery = null
            }
        }
    }
    val linked=remember(nav.current) { ListSelection.read(nav.current) }
    // A cold collection link must use the right publications on its very first page.
    // Search and links with an explicit selection stay independent of device preferences.
    val saved=if (type!=null && linked.books.isEmpty()) {
        if (index==null && loadingIndex) return
        rememberBookSelection(context,index,repo)
    } else null
    if (saved!=null && saved.loading && saved.value==null) return
    val selection=linked.withDefaultBooks(saved?.value.orEmpty())
    val current=index?.types?.find { it.id==type }
    var creating by remember { mutableStateOf(false) }
    if (current != null) {
        if (creating) ItemEditor(current,null,index,local,{ creating = false }) { id ->
            creating = false
            if (id!=null) open(id,term,selection)
        }
    }
    val create:(()->Unit)?=if (current!=null && LocalSpace.current.catalogueEdits.signedIn) ({creating=true}) else null
    CollectionList(context,repo,index,type,local,selected,term,{term=it},selection,{ next ->
        val link=next.route(type,context.sourceVersionId,term)
        if (type!=null && selection.books!=next.books) {
            repo.saveBooks(context.sourceVersionId,next.books)
            saved?.value=next.books
        }
        nav.replace(link)
    },create) { open(it.id,term,selection) }
}
