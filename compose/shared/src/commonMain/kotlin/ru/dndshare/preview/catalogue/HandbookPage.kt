package ru.dndshare.preview.catalogue

import ru.dndshare.preview.*

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
    val index = rememberRequest(repo, context, updated, cache = { repo.localIndex(context) }) {
        repo.handbookIndex(context)
    }
    val id = path.substringAfterLast('/').toLongOrNull()
    val action = rememberAction()
    var offline by remember { mutableStateOf<Library?>(null) }
    var received by remember { mutableIntStateOf(0) }
    LaunchedEffect(repo, context, updated) {
        try { offline = withContext(Dispatchers.Default) { repo.offline(context.sourceId) } }
        catch (e: Exception) { action.error = e.explanation() }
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
            path.startsWith("/handbook/dictionary/") && id != null -> {
                val type = path.removePrefix("/handbook/dictionary/").substringBefore('/').toLong()
                Dictionary(repo, context.sourceId, updated, type, id.takeIf { path.count { ch -> ch == '/' } == 4 })
            }
            path == "/handbook/dictionary" -> Loaded(index) { data ->
                Page(horizontal = 0.dp) {
                    val nav = LocalNav.current
                    var filter by rememberSaveable { mutableStateOf("") }
                    val entries = data.dictionaries.filter { it.name.contains(filter.trim(), ignoreCase = true) }
                    ShareTextButton({ nav.go("/handbook") }) { Text("‹  К коллекциям") }
                    ShareTile(Modifier.fillMaxWidth()) {
                        ShareHeading("Словари")
                        SearchField(filter, "Найти словарь…") { filter = it }
                        entries.forEach { dict ->
                            ShareValueRow(dict.name, "›", onClick = { nav.go("/handbook/dictionary/" + dict.id) })
                        }
                        if (entries.isEmpty()) ShareHint(if (filter.isBlank()) "Для этой системы нет словарей." else "Ничего не найдено")
                    }
                }
            }
            path.startsWith("/handbook/item/") && id != null -> ItemPage(repo,id,offline,index.value,updated)
            path.startsWith("/handbook/objects/") && id!=null && index.value?.types?.none { it.id==id }==true ->
                ForeignCollection(context,id,repo)
            path == "/search" || path.startsWith("/handbook/objects/") ->
                CatalogueWorkspace(context,repo,index.value,id,offline,updated)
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
private fun Landing(index: Index, context: GameContext, repo: Catalogue, download: @Composable () -> Unit) {
    val nav = LocalNav.current
    val groups = remember(index) { collectionGroups(index.types) }
    val prior = LocalSpace.current.priorPreferences
    val books = rememberRequest(context, index.books) {
        repo.selectedBooks(context.sourceVersionId,index.books.map { it.id }.toSet(),prior)
    }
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
                ShareValueRow(dict.name, "›", filled = true, onClick = { nav.go("/handbook/dictionary/" + dict.id) })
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
private fun Dictionary(repo: Catalogue, source: Long, updated: Int, id: Long, selected: Long?) {
    var query by rememberSaveable { mutableStateOf("") }
    val edits = LocalSpace.current.catalogueEdits
    val request = rememberRequest(repo, source, id, updated, cache = { repo.cachedDictionary(source, id) }) {
        repo.handbookDictionary(source, id)
    }
    var editing by remember { mutableStateOf<Suggest?>(null) }
    var creating by remember { mutableStateOf(false) }
    fun close() { editing = null; creating = false }
    if (creating || editing != null) DictionaryEditor(id,editing,::close) { close(); request.retry() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { SearchField(query) { query = it } }
        if (edits.signedIn) ShareIconButton({ creating = true }) { Icon(painterResource(Res.drawable.lucide_plus),"Добавить значение") }
    }
    Loaded(request) { suggestions ->
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            val rows = suggestions.filter { it.matchesSearch(query) }
                .sortedByDescending { it.id == selected }
            if (rows.isEmpty()) item { ShareHint("Ничего не найдено") }
            items(rows, key = { it.id }) { row ->
                DictionaryRow(row,row.id==selected,edit=if (edits.canEdit(row)) ({editing=row}) else null)
            }
        }
    }
}

@Composable
internal fun Collection(context: GameContext, repo: Catalogue, index: Index?, type: Long?, local: Library?,
                        selected:Long?,open:(Long,String)->Unit) {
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
    val selection=remember(nav.current) { ListSelection.read(nav.current) }
    val current=index?.types?.find { it.id==type }
    var creating by remember { mutableStateOf(false) }
    if (current != null) {
        if (creating) ItemEditor(current,null,index,local,{ creating = false }) { id ->
            creating = false
            if (id!=null) open(id,term)
        }
    }
    val create:(()->Unit)?=if (current!=null && LocalSpace.current.catalogueEdits.signedIn) ({creating=true}) else null
    CollectionList(context,repo,index,type,local,selected,term,{term=it},selection,{ next ->
        val link=next.route(type,context.sourceVersionId,term)
        if (type!=null && selection.books!=next.books) repo.saveBooks(context.sourceVersionId,next.books)
        nav.replace(link)
    },create) { open(it.id,term) }
}
