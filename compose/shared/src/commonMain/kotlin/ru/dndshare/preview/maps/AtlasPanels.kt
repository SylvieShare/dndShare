package ru.dndshare.preview.maps

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun RoutePanel(
    book: CampaignBook, atlas: Atlas, active: JsonObject?,
    select: (String) -> Unit, stop: (StopEditor) -> Unit, add: () -> Unit, bend: (String) -> Unit, close: () -> Unit,
) {
    var creating by remember { mutableStateOf(active == null) }
    val route = if (creating) null else active
    val id = route?.text("id")
    var name by remember(id) { mutableStateOf(route?.text("name").orEmpty()) }
    var color by remember(id) { mutableStateOf(route?.text("color") ?: "#a38bfc") }
    var deleting by remember(id) { mutableStateOf<String?>(null) }
    val points = route?.rows("points").orEmpty()
    val ready = book.ready
    ShareDialog(onDismissRequest = close, title = { ShareHeading(if (creating) "Новый маршрут" else "Маршруты") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (atlas.routes.size < 64) ShareChip(creating, { creating = true }) { Text("+ Новый") }
                for (r in atlas.routes) ShareChip(id == r.text("id"), {
                    select(r.text("id")); creating = false
                }) { Text(r.text("name")) }
            }
            ShareLabeledField(name,{ name = it.take(120) },"Маршрут")
            Tint(color) { color = it }
            ShareSecondaryButton({
                book.save(atlas.source) {
                    val patch = atlas.updateRoute(id,name,color)
                    select(patch.value.jsonObject.text("id"))
                    patch
                }
                close()
            },enabled = ready && name.isNotBlank()) { Text(if (id == null) "Создать" else "Сохранить маршрут") }
            if (id != null) {
                SectionHeading("Остановки", points.count { !it.flag("control") })
                val numbers = points.runningFold(0) { n, p -> if (p.flag("control")) n else n + 1 }
                for ((i,point) in points.withIndex()) key(point.text("id")) {
                    val target = atlas.resolve(point)
                    val pid = point.text("id")
                    val control = point.flag("control")
                    val number = numbers[i + 1]
                    val label = if (control) "Изгиб" else "$number. " + target.text("name").ifBlank { "Остановка" }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label,Modifier.weight(1f))
                        if (i > 0) ShareIconButton({
                            book.save(atlas.source) { atlas.reorder(id,i,i-1) }
                        },enabled = ready) { Text("↑") }
                        if (i < points.lastIndex) ShareIconButton({
                            book.save(atlas.source) { atlas.reorder(id,i,i+1) }
                        },enabled = ready) { Text("↓") }
                    }
                    FlowRow {
                        if (!control) ShareTextButton({ stop(StopEditor(id,StopDraft.from(target),pid)) }) { Text("Изменить") }
                        if (i > 0) ShareTextButton({ bend(pid) }) { Text("+ Изгиб") }
                        ShareTextButton({
                            if (deleting == pid) { book.save(atlas.source) { atlas.remove(id,pid) }; deleting = null }
                            else deleting = pid
                        },enabled = ready) {
                            Text(if (deleting == pid) "Подтвердить" else "Убрать",color = Share.colors.danger)
                        }
                    }
                }
                ShareButton(add,enabled = ready) { Text("Добавить точку на карту") }
                ShareTextButton({
                    if (deleting == id) { book.save(atlas.source) { atlas.remove(id) }; close() }
                    else deleting = id
                },enabled = ready) {
                    Text(if (deleting == id) "Подтвердить удаление" else "Удалить маршрут",color = Share.colors.danger)
                }
            }
            Feedback(book.action)
        }
    },confirmButton = { ShareTextButton(close) { Text("Закрыть") } })
}

@Composable
internal fun StopPanel(book: CampaignBook, atlas: Atlas, editor: StopEditor, close: () -> Unit) {
    var draft by remember(editor) { mutableStateOf(editor.draft) }
    val sessions = LocalSpace.current.sessions
    val story = remember(book.view) { sessions.story(book.view) }
    val chapters = rememberRequest(story) { story.chapters().rows("chapters") }
    val locations = rememberRequest(story) { story.world().rows("locations") }
    ShareDialog(onDismissRequest = close, title = { ShareHeading(if (editor.id == null) "Новая остановка" else "Остановка") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ShareLabeledField(draft.name,{ draft = draft.copy(name = it.take(100)) },"Название")
                ShareField(draft.note,{ draft = draft.copy(note = it.take(2000)) },Modifier.fillMaxWidth(),
                    label = { Text("Заметка") },minLines = 2,maxLines = 5)
                Loaded(chapters) { rows ->
                    References("Главы",rows,draft.chapters) { draft = draft.copy(chapters = it) }
                }
                Loaded(locations) { rows ->
                    References("Локации",rows,draft.locations) { draft = draft.copy(locations = it) }
                }
                val id = editor.id
                if (id != null) {
                    val target = atlas.points.firstOrNull { it.text("id") == id }?.let(atlas::resolve)
                    if (target != null && atlas.points.count { atlas.resolve(it) == target } > 1)
                        ShareHint("Изменения затронут все посещения этой точки.")
                }
            }
        },
        confirmButton = { ShareButton({
            book.save(atlas.source) { atlas.stop(editor.route,draft,editor.id) }
            close()
        },enabled = book.ready) { Text("Сохранить") } },
        dismissButton = { ShareTextButton(close) { Text("Отмена") } })
}

@Composable
private fun References(label: String, rows: List<JsonObject>, selected: List<Long>, change: (List<Long>) -> Unit) {
    if (rows.isEmpty()) return
    val names = rows.associate { it.text("id") to it.text("name") }
    ChooseRow(label,names.toList(),selected.map { it.toString() }) { key ->
        val id = key.toLong()
        if (id in selected) change(selected - id) else if (selected.size < 64) change(selected + id)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (id in selected) ShareChip(true,{ change(selected - id) }) {
            Text(names[id.toString()].orEmpty() + " ×")
        }
    }
}
