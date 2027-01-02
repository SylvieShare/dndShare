package ru.dndshare.preview.catalogue

import ru.dndshare.preview.*

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import ru.dndshare.client.model.*
import ru.dndshare.client.character.CatalogueScope
import ru.dndshare.data.*
import ru.dndshare.resources.*
import org.jetbrains.compose.resources.painterResource
import ru.sylvieshare.ui.*

/** The full page owns navigation. A picker keeps query, filters and selection inside the form. */
@Composable
internal fun CollectionList(
    context:GameContext, repo:Catalogue, index:Index?, type:Long?, local:Library?, selected:Long?,
    term:String, changeTerm:(String)->Unit, selection:ListSelection, changeSelection:suspend (ListSelection)->Unit,
    create:(()->Unit)?, accept:(CatalogueItem)->Boolean={ !it.hidden }, quickPath:String?=null,
    sources:CatalogueScope=CatalogueScope(), open:(CatalogueItem)->Unit,
) {
    var menu by remember(context, type) { mutableStateOf<CollectionMenu?>(null) }
    val filterAction = rememberAction()
    val current = index?.types?.find { it.id == type }
    val words=rememberRequest(repo,type,local) {
        val wanted=when(type) {
            1L->setOf(12L,14L,17L)
            6L->setOf(18L,19L)
            5L->setOf(7L)
            else->emptySet()
        }
        local?.metadata?.suggests ?: repo.suggestions(wanted)
    }
    val controls=remember(current) { catalogueControls(current) }
    val grouping=controls.groups.find { it.path==selection.group }
    val allowLegacy=sources.allowLegacy
    val labels=rememberRequest(repo,context,grouping,local,allowLegacy) {
        if (grouping==null) emptyList()
        else catalogueOptions(repo,context,listOf(grouping),local,allowLegacy)[grouping.path].orEmpty()
    }
    fun apply(next: ListSelection) {
        if (filterAction.busy) return
        filterAction.run {
            changeSelection(next)
            menu=null
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val labelWidth = if (create == null) 340.dp else 420.dp
        val labels = maxWidth >= labelWidth && LocalDensity.current.fontScale <= 1.25f
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.weight(1f)) { SearchField(term, "Поиск по названию") { changeTerm(it.take(256)) } }
            for (kind in CollectionMenu.entries) {
                if (kind == CollectionMenu.Sources && index?.books.isNullOrEmpty() && selection.books.isEmpty()) continue
                val count = if (kind == CollectionMenu.Filters) selection.filterCount else selection.books.size
                val icon = if (kind == CollectionMenu.Filters) Res.drawable.lucide_list_filter else Res.drawable.lucide_book_open
                Box {
                    ShareChip(count > 0 || menu == kind, { menu = kind }, Modifier.heightIn(min = Share.sizes.touch)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(painterResource(icon), kind.label, Modifier.size(16.dp))
                            if (labels) Text(kind.label, Modifier.clearAndSetSemantics {}, maxLines = 1)
                        }
                    }
                    if (menu == kind) CollectionFilterMenu(kind, context, index, type, controls, local,
                        allowLegacy, selection, term, filterAction, ::apply) { menu = null }
                }
            }
            if (create!=null) ShareIconButton(create) {
                Icon(painterResource(Res.drawable.lucide_plus), "Добавить запись", tint = Share.colors.highlight)
            }
        }
    }
    if (menu == null) Feedback(filterAction)
    if (selection.size > 0) ActiveFilters(context, selection, controls, index, local, allowLegacy, quickPath, ::apply)
    if (type == null && term.trim().isEmpty()) {
        ShareHint("Ищите по всем разделам выбранной системы.")
        return
    }
    val updated by repo.revision.collectAsState()
    val localOnly=LocalOffline.current
    key(term.trim(), selection, sources, type) {
        var expanded by rememberSaveable { mutableStateOf(listOf<String>()) }
        val scroll = rememberLazyListState()
        var requested by rememberSaveable { mutableIntStateOf(40) }
        key(local, updated,localOnly && repo.needsRefresh(context.sourceId)) {
            val scope = rememberCoroutineScope()
            val query = term.trim()
            val books = selection.books
            val rows = remember { mutableStateListOf<CatalogueItem>() }
            var loading by remember { mutableStateOf(true) }
            var more by remember { mutableStateOf(true) }
            var failure by remember { mutableStateOf<String?>(null) }
            var complete by remember { mutableStateOf<List<CatalogueItem>?>(null) }
            var initial by remember { mutableStateOf(true) }
            val cursor=remember { CatalogueCursor() }
            suspend fun append() {
                if (!initial && (loading || !more)) return
                loading = true
                failure = null
                try {
                    val library = local?.takeUnless { !localOnly && repo.needsRefresh(context.sourceId) }
                    if (library != null || type == null) {
                        val all = complete ?: withContext(Dispatchers.Default) {
                            val entries=library?.filter(context.sourceVersionId,type,query,books=books,filters=selection.fields,sources=sources)
                                ?: repo.allMatches(context,query,books,sources)
                            entries.filter(accept)
                        }.also { complete=it }
                        val end = if (grouping != null) all.size else maxOf(requested, rows.size + 40).coerceAtMost(all.size)
                        rows.addAll(all.subList(rows.size, end))
                        more = end < all.size
                    } else {
                        val target=maxOf(requested,rows.size+40)
                        do {
                            val limit = if (grouping==null) (target-rows.size).coerceIn(40,500) else 500
                            val batch=withContext(Dispatchers.Default) {
                                repo.page(context,type,query,null,cursor.offset,limit,books,selection.fields,sources)
                            }
                            rows.addAll(cursor.consume(batch,limit,accept))
                            more=cursor.more
                        } while (more && (grouping!=null || rows.size<target))
                    }
                    requested = rows.size.coerceAtLeast(40)
                } catch (e: Exception) { failure = e.explanation() }
                finally { loading = false; initial = false }
            }
            LaunchedEffect(Unit) { if (query.isNotBlank()) delay(260); append() }
            val groups = remember(rows.size, grouping, labels.value) {
                catalogueGroups(rows.toList(), grouping, labels.value.orEmpty())
            }
            LaunchedEffect(selected,groups) {
                if (grouping!=null && selected!=null) {
                    val chosen=groups.firstOrNull { group -> group.entries.any { it.id==selected } }
                    if (chosen!=null && chosen.key !in expanded) expanded=expanded+chosen.key
                }
            }
            if (initial) {
                repeat(4) { ShareSkeleton(Modifier.height(64.dp)) }
            } else
            LazyColumn(state = scroll, verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                for (group in groups) {
                    if (grouping!=null) {
                        val openGroup=group.key in expanded
                        item(key="group/"+group.key) {
                            SectionHeading(group.title,group.entries.size,openGroup) {
                                expanded=if (openGroup) expanded-group.key else expanded+group.key
                            }
                        }
                        if (!openGroup) continue
                    }
                    items(group.entries, key = { "entry/"+it.id }) { item ->
                        CatalogueRow(item,current ?: index?.types?.find { it.id==item.typeId },selected==item.id,words.value.orEmpty()) {
                            open(item)
                        }
                    }
                }
                if (loading) items(4) { ShareSkeleton(Modifier.height(64.dp)) }
                else if (more) item {
                    failure?.let { ShareHint(it) }
                    ShareTextButton({ scope.launch { append() } }, Modifier.fillMaxWidth()) {
                        Text(if (failure == null) "Показать ещё" else "Повторить")
                    }
                } else if (rows.isEmpty()) item { ShareHint("Ничего не найдено") }
            }
        }
    }
}
