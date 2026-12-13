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
import kotlinx.coroutines.*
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

/** Local writes are serialized and coalesced. Leaving the screen does not cancel the last local commit. */
private class Buffer(initial: SavedMap, private val repo: Maps, private val scope: CoroutineScope) {
    var value by mutableStateOf(initial)
        private set
    var writing by mutableStateOf(false)
        private set
    var failure by mutableStateOf<String?>(null)
        private set
    private var persisted = initial

    fun stage(next: SavedMap) {
        value = next
        if (writing) return
        writing = true
        failure = null
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                withContext(NonCancellable) {
                    while (persisted != value) {
                        val target = value
                        withContext(Dispatchers.Default) { repo.stage(persisted, target) }
                        persisted = target
                    }
                }
            } catch (error: Exception) {
                failure = error.explanation()
            } finally { writing = false }
        }
    }

    fun accept(saved: SavedMap) {
        persisted = saved
        value = saved
        failure = null
    }
}

@Composable
internal fun ColumnScope.MapEditor(initial: SavedMap, request: Request<SavedMap>, repo: Maps) {
    val id = initial.id
    val scope = rememberCoroutineScope()
    val buffer = remember(repo, id) { Buffer(initial, repo, scope) }
    val action = rememberAction()
    LaunchedEffect(initial) {
        if (!buffer.writing && !buffer.value.dirty && buffer.failure == null) buffer.accept(initial)
    }
    val saved = buffer.value
    val draft = saved.draft
    val models = rememberRequest(id, cache = repo::cachedModels) { repo.models() }
    val byId = remember(models.value) { models.value.orEmpty().associateBy { it.id } }
    var picking by remember { mutableStateOf(false) }
    var active by remember { mutableStateOf<TileModel?>(null) }
    var rotation by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    val ready = !action.busy && !buffer.writing && buffer.failure == null
    val unlocked = !action.busy && !saved.conflict && saved.sending == null
    val valid = saved.title.isNotBlank() && (draft.edits.isNotEmpty() || saved.title.trim() != draft.remote.text("name"))
    fun accept(next: SavedMap) {
        buffer.accept(next)
        request.value = next
    }
    fun save() {
        action.run {
            try {
                val result = repo.save(buffer.value)
                accept(result)
                if (result.dirty && !result.conflict) action.error = "Объединили изменения. Проверьте и сохраните карту ещё раз."
            } catch (failure: Exception) {
                failure.explanation()
                val cached = repo.cached(id)
                if (cached == null) {
                    request.value = null
                    request.retry()
                } else if (cached.draft == buffer.value.draft && cached.title == buffer.value.title) {
                    accept(cached)
                }
                throw failure
            }
        }
    }
    LaunchedEffect(saved.sending) {
        if (saved.sending != null) {
            while (true) {
                delay(30000)
                if (!action.busy) save()
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        ShareField(saved.title, { buffer.stage(buffer.value.copy(title = it.take(160))) },
            Modifier.weight(1f), enabled = unlocked, singleLine = true, label = { Text("Название карты") })
        ShareTextButton(::save, enabled = valid && !saved.conflict && ready) {
            Text(if (saved.sending != null) "Повторить" else "Сохранить")
        }
    }
    if (saved.dirty || buffer.writing || buffer.failure != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ShareHint(buffer.failure ?: when {
                buffer.writing -> "Сохраняем на устройстве…"
                saved.conflict -> "Карта изменена в другом окне. Локальный черновик сохранён."
                saved.sending != null -> "Ждём подтверждения сервера. Повторим автоматически."
                else -> "Черновик на устройстве"
            }, Modifier.weight(1f))
            if (buffer.failure != null) {
                ShareTextButton({ buffer.stage(buffer.value) }) { Text("Повторить") }
            } else if (saved.sending == null) {
                ShareTextButton({ confirm = true }, enabled = ready) { Text("Сбросить") }
            }
        }
    }
    if (confirm) ShareDialog(
        onDismissRequest = { confirm = false },
        title = { ShareHeading("Сбросить черновик?") },
        text = { Text("Локальные правки этой карты будут удалены после загрузки версии сервера.") },
        confirmButton = { ShareButton({
            confirm = false
            action.run { accept(repo.discard(buffer.value)) }
        }) { Text("Загрузить с сервера") } },
        dismissButton = { ShareTextButton({ confirm = false }) { Text("Отмена") } },
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ShareSecondaryButton({ picking = true }, enabled = models.value != null && unlocked) { Text("Плитки") }
        if (active != null) {
            ShareTextButton({ rotation = (rotation + 90) % 360 }) { Text("$rotation°") }
            ShareTextButton({ active = null }) { Text("Панорама") }
        }
        ShareTextButton({ buffer.stage(buffer.value.copy(draft = buffer.value.draft.undo())) },
            enabled = draft.edits.isNotEmpty() && unlocked) { Text("Отменить") }
    }
    if (models.failure != null) ShareTextButton(models::retry) { Text("Повторить загрузку моделей") }
    if (picking) TilePicker(models.value.orEmpty()) { picking = false; active = it }
    Feedback(action)
    val tool = active
    ShareHint(if (tool == null) "План карты · ${draft.document["tiles"].arrayValue().size} плиток"
        else tool.name + " · выберите клетку")
    MapPlan(draft.document, Modifier.weight(1f).fillMaxWidth(), byId) { x, y ->
        if (tool != null && unlocked) {
            action.error = try {
                val current = buffer.value
                buffer.stage(current.copy(draft = current.draft.place(tool, byId, x, y, rotation)))
                null
            } catch (failure: IllegalArgumentException) { failure.message }
        }
    }
}
