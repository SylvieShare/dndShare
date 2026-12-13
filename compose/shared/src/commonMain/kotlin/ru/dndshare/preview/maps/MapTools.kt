package ru.dndshare.preview.maps

import ru.dndshare.preview.*

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.sylvieshare.ui.*

@Composable
internal fun CreateMap(repo: Maps, close: () -> Unit) {
    val nav = LocalNav.current
    val action = rememberAction()
    var name by remember { mutableStateOf("") }
    var width by remember { mutableIntStateOf(30) }
    var height by remember { mutableIntStateOf(22) }
    ShareDialog(
        onDismissRequest = { if (!action.busy) close() },
        title = { ShareHeading("Новая карта") },
        text = {
            Column {
                ShareField(name, { name = it.take(160) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Название") })
                Counter("Ширина", width, 2..160) { width = it }
                Counter("Высота", height, 2..160) { height = it }
                if (width * height > 16000) ShareHint("Допустимо не больше 16 000 клеток.")
                Feedback(action)
            }
        },
        confirmButton = {
            ShareButton({
                action.run {
                    val id = repo.create(name, width, height).text("id")
                    close()
                    nav.go("/maps/editor/$id")
                }
            }, enabled = name.isNotBlank() && width * height <= 16000, busy = action.busy) { Text("Создать") }
        },
        dismissButton = { ShareTextButton(close, enabled = !action.busy) { Text("Отмена") } },
    )
}

@Composable
private fun TilePicker(models: List<TileModel>, select: (TileModel?) -> Unit) {
    var search by remember { mutableStateOf("") }
    val filtered = remember(search, models) {
        models.filter { !it.hidden && (it.name + " " + it.collectionName).contains(search.trim(), true) }
    }
    ShareDialog(onDismissRequest = { select(null) }, title = { ShareHeading("Плитки") },
        text = {
            Column {
                SearchField(search, "Название или набор") { search = it }
                if (filtered.isEmpty()) ShareHint("Нет доступных плиток.")
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(filtered, key = { it.id }) { row ->
                        ShareTile(Modifier.fillMaxWidth(), onClick = { select(row) },
                            color = Share.colors.popup, padding = PaddingValues(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Artwork(row.previewUrl, row.name, Modifier.size(48.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(row.name)
                                    ShareHint(row.collectionName + " · ${row.width} × ${row.height}")
                                }
                            }
                        }
                    }
                }
            }
        }, confirmButton = { ShareTextButton({ select(null) }) { Text("Закрыть") } })
}

@Composable
internal fun ColumnScope.MapEditor(map: JsonObject, request: Request<JsonObject>, repo: Maps) {
    val id = map.text("id")
    val action = rememberAction()
    var draft by remember(map) { mutableStateOf(MapDraft(map)) }
    val models = rememberRequest(id) { repo.models() }
    val byId = remember(models.value) { models.value.orEmpty().associateBy { it.id } }
    var picking by remember { mutableStateOf(false) }
    var active by remember { mutableStateOf<TileModel?>(null) }
    var rotation by remember { mutableIntStateOf(0) }
    var title by remember(map) { mutableStateOf(map.text("name")) }
    val rename = title.trim() != draft.current.text("name")
    val dirty = draft.edits.isNotEmpty() || rename
    val pending = remember(draft, title) {
        if (rename) draft.change(SheetPatch(path = sheetPath("name"), value = JsonPrimitive(title.trim()))) else draft
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        ShareField(title, { title = it.take(160) }, Modifier.weight(1f), enabled = !action.busy,
            singleLine = true, label = { Text("Название карты") })
        ShareTextButton({
            action.run {
                repo.save(id, pending)
                val updated = repo.get(id)
                request.value = updated
            }
        }, enabled = dirty && title.isNotBlank() && !action.busy) { Text("Сохранить") }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ShareSecondaryButton({ picking = true }, enabled = models.value != null && !action.busy) { Text("Плитки") }
        if (active != null) {
            ShareTextButton({ rotation = (rotation + 90) % 360 }) { Text("$rotation°") }
            ShareTextButton({ active = null }) { Text("Панорама") }
        }
        ShareTextButton({ draft = draft.undo() }, enabled = draft.edits.isNotEmpty() && !action.busy) { Text("Отменить") }
    }
    if (models.failure != null) ShareTextButton(models::retry) { Text("Повторить загрузку моделей") }
    if (picking) TilePicker(models.value.orEmpty()) { picking = false; active = it }
    Feedback(action)
    val tool = active
    ShareHint(if (tool == null) "План карты · ${draft.document["tiles"].arrayValue().size} плиток"
        else tool.name + " · выберите клетку")
    MapPlan(draft.document, Modifier.weight(1f).fillMaxWidth(), byId) { x, y ->
        if (tool != null && !action.busy) {
            action.error = try {
                draft = draft.place(tool, byId, x, y, rotation)
                null
            } catch (failure: IllegalArgumentException) { failure.message }
        }
    }
}
