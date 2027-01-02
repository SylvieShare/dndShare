package ru.dndshare.preview.maps

import ru.dndshare.preview.*

import androidx.compose.foundation.layout.*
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
internal fun TilePicker(models:List<TileModel>,objects:Boolean?,unlocked:Boolean,chosen:String?,
                        catalogue:Request<List<TileModel>>,select:(TileModel?)->Unit) {
    val title=when (objects) { true -> "Модели предметов";false -> "Плитки";null -> "Справочник моделей" }
    ShareDialog(onDismissRequest={ select(null) },title={ ShareHeading(title) },text={
        Column(Modifier.fillMaxWidth().heightIn(max=530.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            catalogue.failure?.let { ShareHint(it) }
            ModelList(models,objects,chosen,unlocked,select)
        }
    },dismissButton={
        ShareTextButton(catalogue::retry,enabled=!catalogue.loading) {
            Text(if (catalogue.loading) "Загрузка моделей…" else "Обновить модели")
        }
    },confirmButton={ ShareTextButton({ select(null) }) { Text("Закрыть") } })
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

internal class SaveChoice(val active:Boolean,val change:((Boolean)->Unit)?,val message:String)

@Composable
internal fun ColumnScope.MapEditor(initial: SavedMap, request: Request<SavedMap>, repo: Maps) {
    val id = initial.id
    val scope = rememberCoroutineScope()
    val buffer = remember(repo, id) { Buffer(initial, repo, scope) }
    val action = rememberAction()
    val automatic=rememberRequest(repo,id) { repo.autoSave(id) }
    val studio=remember(repo,id) { EditorCanvasState() }
    // A recovered draft always needs one explicit save, even if this map
    // normally syncs automatically. Leave interrupted deliveries untouched.
    var hold by remember(buffer) { mutableStateOf(initial.dirty && initial.sending==null) }
    LaunchedEffect(initial) {
        if (!buffer.writing && !buffer.value.dirty && buffer.failure == null && buffer.value!=initial) {
            studio.history=MapHistory()
            hold=initial.dirty && initial.sending==null
            buffer.accept(initial)
        }
    }
    val saved = buffer.value
    val draft = saved.draft
    val models = rememberRequest(id, cache = repo::cachedModels) { repo.models() }
    val byId = remember(models.value) { models.value.orEmpty().associateBy { it.id } }
    var confirm by remember { mutableStateOf(false) }
    var comparing by remember(saved.conflict) { mutableStateOf(saved.conflict) }
    LaunchedEffect(saved.dirty,buffer.writing,buffer.failure) {
        if (!saved.dirty && !buffer.writing && buffer.failure==null) hold=false
    }
    val ready = !action.busy && !buffer.writing && buffer.failure == null
    val unlocked = !action.busy && !saved.conflict && saved.sending == null
    val valid = saved.title.isNotBlank() && (draft.edits.isNotEmpty() || saved.title.trim() != draft.remote.text("name"))
    fun accept(next: SavedMap) {
        hold=next.dirty && next.sending==null
        buffer.accept(next)
        request.value = next
    }
    fun save(afterPause:Boolean=false) {
        if (action.busy || buffer.writing || buffer.failure!=null || buffer.value!=saved) return
        action.run {
            try {
                val result = repo.save(saved,automatic=afterPause)
                if (result.dirty && !result.conflict) studio.history=MapHistory()
                accept(result)
                if (result.dirty && !result.conflict) action.error = "Объединили изменения. Проверьте и сохраните карту ещё раз."
            } catch (failure: Exception) {
                failure.explanation()
                hold=true
                if (afterPause) automatic.retry()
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
    val offline=LocalOffline.current
    val recovered=remember(buffer) { initial.sending }
    LaunchedEffect(saved.sending,offline) {
        if (!offline && saved.sending != null) {
            // A restored packet has already been approved. A newly failed request
            // retains the retry interval, and unsent drafts still require manual save.
            if (saved.sending==recovered) save()
            while (true) {
                delay(30000)
                if (!action.busy) save()
            }
        }
    }
    var details by remember { mutableStateOf(false) }
    var reference by remember { mutableStateOf(false) }
    ExitMap(studio,saved.dirty && saved.sending==null,buffer.writing,buffer.failure) { buffer.stage(buffer.value) }
    val enabled=automatic.value==true
    val change:((Boolean)->Unit)?=if (ready && automatic.value!=null && (enabled || !saved.dirty)) {
        { on -> action.run {
            repo.setAutoSave(saved,on)
            automatic.value=on
            hold=false
        } }
    } else null
    val choice=SaveChoice(enabled,change,automatic.failure ?: when {
        !ready || automatic.loading -> "Ожидаем сохранения на устройстве."
        else -> "Для включения автосохранения сначала сохраните или сбросьте черновик."
    })
    val schedule=enabled && !hold && unlocked && ready && valid && !offline && !automatic.loading
    val paused=studio.interacting || details || reference || confirm
    val candidate=if (ready && !paused && !models.loading && models.failure==null && !request.loading)
        saved.previewTarget() else null
    AutomaticPreviews(listOfNotNull(candidate),8000L)
    LaunchedEffect(saved,schedule,paused) {
        if (schedule && !paused) {
            delay(1800)
            if (!studio.interacting && !details && !reference && !confirm) save(afterPause=true)
        }
    }
    val message=buffer.failure ?: when {
        buffer.writing -> "Сохраняем на устройстве…"
        saved.conflict -> "Две версии · сравнить"
        saved.sending!=null -> "Ждём подтверждения сервера. Повторим автоматически."
        saved.dirty && hold && enabled -> "Черновик · сохраните вручную"
        schedule -> "Сохраним после паузы"
        saved.dirty -> "Черновик на устройстве"
        else -> null
    }
    EditorHeader(studio,saved.title,message,unlocked,
        rename={ buffer.stage(buffer.value.copy(title=it)) },
        canSave=valid && !saved.conflict && ready,retry=saved.sending!=null,saving=action.busy,
        save={ save() },openReference={ reference=true },
        details=if (message==null) null else ({ if (saved.conflict) comparing=true else details=true }))
    if (comparing && saved.conflict) MapReviewDialog(repo,saved,byId,
        close={ comparing=false },lost={ request.value=null;request.retry() }) { next ->
        studio.history=MapHistory()
        action.error=null
        accept(next)
    }
    if (details && message!=null) EditorHistoryMenu(message,ready && saved.sending==null,buffer.failure!=null,
        repeatWrite={ details=false;buffer.stage(buffer.value) },reset={ details=false;confirm=true },close={ details=false })
    LaunchedEffect(message) { if (message==null) details=false }
    if (confirm) ShareDialog(
        onDismissRequest = { confirm = false },
        title = { ShareHeading("Сбросить черновик?") },
        text = { Text("Локальные правки этой карты будут удалены после загрузки версии сервера.") },
        confirmButton = { ShareButton({
            confirm = false
            action.run {
                accept(repo.discard(buffer.value))
                studio.history=MapHistory()
            }
        }) { Text("Загрузить с сервера") } },
        dismissButton = { ShareTextButton({ confirm = false }) { Text("Отмена") } },
    )
    if (models.failure != null && models.value == null) ShareTextButton(models::retry) { Text("Повторить загрузку моделей") }
    EditorTools(draft,byId,unlocked,action,studio,choice,reference,{ reference=false },models) { change ->
        action.error = try {
            val current = buffer.value
            buffer.stage(current.copy(draft = change(current.draft)))
            null
        } catch (failure: IllegalArgumentException) { failure.message ?: "Проверьте параметры." }
    }
}
