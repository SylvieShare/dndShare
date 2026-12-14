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
import kotlin.math.roundToInt

private data class ConfirmMap(val map: MapSummary,val publish: Boolean)

@Composable
internal fun MapList(startNew: Boolean = false) {
    val repo = LocalSpace.current.maps
    val nav = LocalNav.current
    var scope by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var grid by rememberSaveable { mutableStateOf(true) }
    var tags by rememberSaveable(scope) { mutableStateOf(emptyList<String>()) }
    var creating by rememberSaveable { mutableStateOf(startNew) }
    var confirm by remember { mutableStateOf<ConfirmMap?>(null) }
    if (creating) CreateMap(repo) {
        creating = false
        if (startNew) nav.go("/maps")
    }
    val group = MapGroup.entries[scope]
    val request = rememberRequest(group,cache = { repo.cachedList(group) }) { repo.list(group) }
    val drafts = rememberRequest(repo,request.revision) { repo.pendingIds() }
    val action = rememberAction()
    val icons = listOf(Res.drawable.lucide_map,Res.drawable.lucide_bookmark_check,Res.drawable.lucide_layout_grid)
    val wide = LocalWindow.current == ShareWindow.Desktop
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Spacer(Modifier.height(8.dp))
        Text("Собирайте свои карты и делитесь ими в бесплатном каталоге.",style = MaterialTheme.typography.bodyMedium)
        ShareIconTabs(listOf("Мои","Подписки","Каталог"),scope,{ scope = it },selectedLabelOnly = !wide,distribute = true) {
            Icon(painterResource(icons[it]),null,Modifier.size(20.dp))
        }
        val choices = remember(request.value) { request.value.orEmpty().flatMap { it.tags }.distinct().sorted() }
        val search: @Composable () -> Unit = {
            ShareField(query,{ query = it },Modifier.fillMaxWidth(),singleLine = true,
                placeholder = { Text("Название или тег…") })
        }
        if (!wide) search()
        Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (wide) Box(Modifier.weight(1f)) { search() }
            Box(Modifier.weight(1f)) {
                if (choices.isEmpty()) ShareHint("Нет тегов")
                else ChooseRow("Теги",choices.map { it to it },tags) { tag ->
                    tags = if (tag in tags) tags - tag else tags + tag
                }
            }
            for ((type,icon) in listOf(true to Res.drawable.lucide_layout_grid,false to Res.drawable.lucide_list)) {
                ShareIconButton({ grid = type },Modifier.background(Share.colors.raised,MaterialTheme.shapes.small)) {
                    Icon(painterResource(icon),if (type) "Плитка" else "Список",Modifier.size(19.dp),
                        tint = if (grid == type) Share.colors.highlight else Share.colors.muted)
                }
            }
        }
        if (tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            for (tag in tags) ShareChip(true,{ tags = tags - tag }) { Text("$tag ×") }
        }
        if (confirm == null) Feedback(action)
        Loaded(request) { result ->
            val rows = result.filter { m ->
                (m.name + " " + m.author + " " + m.tags.joinToString()).contains(query.trim(),true) &&
                    m.tags.containsAll(tags)
            }
            LazyVerticalGrid(if (grid) GridCells.Adaptive(315.dp) else GridCells.Fixed(1),
                contentPadding = PaddingValues(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (rows.isEmpty()) item { ShareHint(if (result.isEmpty()) "Здесь пока нет карт." else "Карты не найдены.") }
                items(rows,key = { it.id }) { row ->
                    val dirty = row.id in drafts.value.orEmpty()
                    val ready = !action.busy && !request.loading
                    ShareTile(Modifier.fillMaxWidth(),onClick = { nav.go("/maps/editor/" + row.id) }) {
                        if (grid && row.previewUrl != null) Artwork(row.previewUrl,row.name,Modifier.fillMaxWidth().height(148.dp))
                        Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (!grid && row.previewUrl != null) Artwork(row.previewUrl,row.name,Modifier.size(86.dp))
                            Column(Modifier.weight(1f)) {
                                Display(row.name,24f)
                                ShareHint(when {
                                    dirty -> "Черновик на устройстве"
                                    row.publishedAt == null -> "Черновик"
                                    else -> "Опубликована"
                                })
                                if (row.author.isNotBlank()) Text(row.author)
                                ShareHint("${row.width.toInt()} × ${row.height.toInt()} клеток · ${row.tileCount} плиток · ${row.objectCount} объектов")
                            }
                        }
                        if (row.tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (tag in row.tags) ShareChip(tag in tags,{
                                tags = if (tag in tags) tags - tag else tags + tag
                            }) { Text(tag) }
                        }
                        if (row.publishedAt != null) {
                            ShareHint(if (row.ratingCount == 0) "Нет оценок" else
                                "Рейтинг · " + (row.rating * 10).roundToInt()/10.0 + " из 5 · " + row.ratingCount)
                            if (!row.owned) FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                for (n in 1..5) ShareChip(row.myRating == n,{
                                    action.run { repo.rate(row,if (row.myRating == n) 0 else n); request.retry() }
                                },enabled = ready) { Text(n.toString()) }
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (!row.owned) ShareTextButton({
                                action.run { repo.subscribe(row.id,!row.subscribed); request.retry() }
                            },enabled = ready) { Text(if (row.subscribed) "Отписаться" else "Подписаться") }
                            if (row.owned && row.publishedAt == null) ShareSecondaryButton({
                                confirm = ConfirmMap(row,true)
                            },enabled = ready && !dirty && row.revision > 0) { Text("Опубликовать") }
                            if (row.owned || row.subscribed) ShareIconButton({
                                action.run { nav.go("/maps/editor/" + repo.copy(row.id).text("id")) }
                            },enabled = ready && !dirty) { Icon(painterResource(Res.drawable.lucide_copy),"Создать личную копию") }
                            if (row.owned && row.publishedAt == null) ShareIconButton({
                                confirm = ConfirmMap(row,false)
                            },enabled = ready && !dirty) { Icon(painterResource(Res.drawable.lucide_trash),"Удалить карту",tint = Share.colors.danger) }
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
    val next = if (input.isBlank()) current else current + input.trim()
    ShareDialog(onDismissRequest = close,title = { ShareHeading("Теги карты") },text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            ShareLabeledField(input,{ input = it.take(64) },"Новый тег")
            ShareTextButton({ current = next; input = "" },enabled = input.isNotBlank() && current.size < 32) { Text("Добавить") }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (tag in current.distinct()) ShareChip(true,{ current = current.filterNot { it == tag } }) { Text("$tag ×") }
            }
        }
    },confirmButton = { ShareButton({ edit { it.tags(next) }; close() },enabled = next.size <= 32) { Text("Применить") } },
        dismissButton = { ShareTextButton(close) { Text("Отмена") } })
}
