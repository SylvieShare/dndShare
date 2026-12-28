package ru.dndshare.preview.maps

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

private data class ConfirmMap(val map: MapSummary,val publish: Boolean)

@Composable
internal fun MapList(startNew: Boolean = false, copySource: String? = null) =
    MapLibrary(rememberAction(),startNew,copySource)

@Composable
internal fun MapLibrary(action:Action,startNew:Boolean=false,copySource:String?=null,
                        choose:(suspend (MapSummary)->Unit)?=null) {
    val picker=choose!=null
    var inspect by remember { mutableStateOf<String?>(null) }
    val repo = LocalSpace.current.maps
    val admin=LocalSpace.current.administration.admin
    var editingModels by remember { mutableStateOf(false) }
    val nav = LocalNav.current
    var scope by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var grid by rememberSaveable { mutableStateOf(!picker) }
    var tags by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var creating by rememberSaveable { mutableStateOf(startNew) }
    var confirm by remember { mutableStateOf<ConfirmMap?>(null) }
    var snapshot by remember { mutableStateOf<MapSummary?>(null) }
    if (admin && editingModels) {
        ModelLibrary { editingModels=false }
        return
    }
    if (creating) CreateMap(repo) {
        creating = false
        if (startNew) nav.go("/maps")
    }
    val group = MapGroup.entries[scope]
    val request = rememberRequest(repo,group,cache = { repo.cachedList(group) }) { repo.list(group) }
    snapshot?.let { row-> MapPreviewDialog(row,{snapshot=null}) { snapshot=null;request.retry() } }
    val drafts = rememberRequest(repo,request.revision) { repo.pendingIds() }
    if (copySource != null) {
        val cancel = { if (!action.busy) nav.replace("/maps") }
        ShareDialog(onDismissRequest = cancel, title = { ShareHeading("Создать копию карты?") },
            text = { Column { Text("Копия появится в ваших картах и откроется в редакторе."); Feedback(action) } },
            confirmButton = { ShareButton({
                action.run { nav.replace("/maps/editor/"+repo.copy(copySource).text("id")) }
            },enabled=!action.busy) { Text("Создать копию") } },
            dismissButton = { ShareTextButton(cancel) { Text("Отмена") } })
    }
    val icons = listOf(Res.drawable.lucide_map,Res.drawable.lucide_bookmark_check,Res.drawable.lucide_layout_grid)
    val wide = LocalWindow.current == ShareWindow.Desktop
    val ready=!action.busy && !request.loading && request.failure==null
    fun select(row:MapSummary) {
        if (picker && row.usable) {
            if (ready && row.id !in drafts.value.orEmpty() && drafts.value!=null)
                action.run {
                    if (row.id in repo.pendingIds()) {
                        drafts.retry()
                        throw Problem(409,"Сначала сохраните черновик карты.")
                    }
                    requireNotNull(choose)(row)
                }
        } else if (row.publishedAt!=null) inspect=row.id
        else nav.go("/maps/editor/"+row.id)
    }
    fun subscribe(row:MapSummary) {
        action.run {
            repo.subscribe(row.id,!row.subscribed)
            if (group==MapGroup.Following && row.subscribed) inspect=null
            request.retry()
        }
    }
    fun rate(row:MapSummary,score:Int) {
        action.run { repo.rate(row,score); request.retry() }
    }
    fun duplicate(row:MapSummary) {
        action.run { nav.go("/maps/editor/"+repo.copy(row.id).text("id")) }
    }
    val current=inspect?.let { id -> request.value?.find { it.id==id } }
    if (current!=null) PublishedMap(current,ready,action,close={ inspect=null },
        subscribe={ subscribe(current) },rate={ rate(current,it) },duplicate={ duplicate(current) },
        choose=if (picker && current.usable) ({ select(current) }) else null)
    Column(Modifier.fillMaxSize().padding(horizontal = if(picker) 0.dp else if (wide) 28.dp else 16.dp),
        verticalArrangement=Arrangement.spacedBy(if (picker) 8.dp else 12.dp)) {
        if (!picker) Spacer(Modifier.height(if (wide) 24.dp else 12.dp))
        if (!picker) Text("Собирайте свои карты и делитесь ими в бесплатном каталоге.",style = MaterialTheme.typography.bodyMedium,color=Share.colors.secondary)
        ShareIconTabs(listOf("Мои","Подписки","Каталог"),scope,{ if(!action.busy) scope = it },selectedLabelOnly = !wide,distribute = true) {
            Icon(painterResource(icons[it]),null,Modifier.size(20.dp))
        }
        if (!picker && admin && scope==2) ShareTextButton({ editingModels=true }) { Text("Справочник 3D-моделей") }
        val choices=remember(request.value) { availableMapTags(request.value.orEmpty().flatMap { it.tags }) }
        LaunchedEffect(choices,request.loading) {
            if (!request.loading && request.value!=null) tags=choices.filter { name -> tags.any { it.equals(name,true) } }
        }
        fun toggle(tag:String) {
            val current=tags.firstOrNull { it.equals(tag,true) }
            tags=if (current!=null) tags-current else tags+tag
        }
        key(scope) { LibraryQuery(query,{ query=it },choices,tags,::toggle,grid) { grid=it } }
        if (confirm == null && current==null) Feedback(action)
        Loaded(request) { result ->
            val rows=remember(result,query,tags) { result.filter { matchesMapTags(it.name,it.tags,query,tags) } }
            val scroll=rememberLazyGridState()
            if (!picker) LibraryPreviews(scroll,rows,ready && confirm==null && snapshot==null &&
                current==null && !creating && drafts.value!=null) { target,url ->
                request.value=request.value?.map { row ->
                    if (row.previewTarget()==target) row.copy(previewUrl=url,previewStale=false) else row
                }
            }
            LazyVerticalGrid(if (grid) GridCells.Adaptive(280.dp) else GridCells.Fixed(1),state=scroll,
                modifier = Modifier.sharePageTransition(scope to grid, scope),
                contentPadding=PaddingValues(top=4.dp,bottom=16.dp),
                horizontalArrangement=Arrangement.spacedBy(18.dp),verticalArrangement=Arrangement.spacedBy(18.dp)) {
                if (rows.isEmpty()) item(span={ GridItemSpan(maxLineSpan) }) {
                    MapMissing(group,query.isNotBlank() || tags.isNotEmpty()) { query="";tags=emptyList() }
                }
                items(rows,key = { it.id }) { row ->
                    val dirty = row.id in drafts.value.orEmpty()
                    val usable=ready && !dirty && drafts.value!=null
                    ShareTile(Modifier.fillMaxWidth(),onClick = { select(row) },enabled=!action.busy && (!picker || !row.usable || usable),
                        color=if(picker) Share.colors.raised else Share.colors.surface,padding=PaddingValues(12.dp),gap=12.dp) {
                        val manual=if (!picker && row.owned && (row.previewStale || row.previewUrl.isNullOrBlank()))
                            ({ snapshot=row }) else null
                        MapTileDetails(row,grid,dirty,tags,::toggle,if (usable) manual else null)
                        if (row.publishedAt!=null) MapRating(row,ready) { rate(row,it) }
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                            if (!row.owned && row.publishedAt!=null) MapSubscription(row,ready) { subscribe(row) }
                            if (picker && row.usable) ShareSecondaryButton({ select(row) },enabled=usable) { Text("Выбрать") }
                            if (picker && dirty) ShareHint("Перед добавлением сохраните правки в редакторе.")
                            if (!picker) {
                                if (row.owned && row.publishedAt == null) ShareSecondaryButton({
                                    confirm = ConfirmMap(row,true)
                                },enabled = ready && !dirty && row.revision > 0) {
                                    Icon(painterResource(Res.drawable.lucide_globe),null,Modifier.size(16.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Опубликовать")
                                }
                                if (row.usable) ShareIconButton({ duplicate(row) },enabled=usable) { Icon(painterResource(Res.drawable.lucide_copy),"Создать личную копию",Modifier.size(17.dp)) }
                                if (row.owned && row.publishedAt == null) ShareIconButton({
                                    confirm = ConfirmMap(row,false)
                                },enabled = ready && !dirty) { Icon(painterResource(Res.drawable.lucide_trash),"Удалить карту",Modifier.size(17.dp),tint = Share.colors.danger) }
                            }
                        }
                    }
                }
            }
        }
    }
    confirm?.let { job ->
        fun cancel() { if (!action.busy) { confirm = null; action.error = null } }
        ShareDialog(onDismissRequest = ::cancel,
            title = { ShareHeading(if (job.publish) "Опубликовать карту?" else "Удалить карту?") },
            text = { Column {
                Text("«" + job.map.name + "»")
                if (job.publish) Text("Карта станет доступна в общем каталоге. В дальнейшем редактировать можно будет личную копию.")
                else Text("Эта карта будет удалена из личной библиотеки.")
                Feedback(action)
            } },
            confirmButton = { ShareButton({ action.run {
                if (job.publish) repo.publish(job.map) else repo.delete(job.map)
                confirm = null
                request.retry()
            } },busy = action.busy,destructive = !job.publish) { Text(if (job.publish) "Опубликовать" else "Удалить") } },
            dismissButton = { ShareTextButton(::cancel,enabled = !action.busy) { Text("Отмена") } })
    }
}

@Composable
internal fun TagsDialog(doc: JsonObject,edit: ((MapDraft) -> MapDraft) -> Unit,close: () -> Unit) {
    var current by remember { mutableStateOf(doc["tags"].arrayValue().map { it.jsonPrimitive.content }) }
    var input by remember { mutableStateOf("") }
    val checked=remember(input,current) { runCatching { normalizeMapTags(current+input) } }
    val next=checked.getOrNull()
    ShareDialog(onDismissRequest = close,title = { ShareHeading("Теги карты") },text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            ShareLabeledField(input,{ input = it },"Новый тег")
            checked.exceptionOrNull()?.let { ShareHint(it.message.orEmpty()) }
            ShareTextButton({ next?.let { current=it;input="" } },enabled = input.isNotBlank() && next!=null) { Text("Добавить") }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (tag in current.distinct()) ShareChip(true,{ current = current.filterNot { it == tag } }) { Text("$tag ×") }
            }
        }
    },confirmButton = { ShareButton({ next?.let { clean -> edit { it.tags(clean) };close() } },enabled = next!=null) { Text("Применить") } },
        dismissButton = { ShareTextButton(close) { Text("Отмена") } })
}
