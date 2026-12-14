package ru.dndshare.preview.sessions

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.sylvieshare.ui.*
import ru.dndshare.preview.*

@Composable
internal fun StoryPage(view: SessionView, state: StoryCanvasState, refresh: () -> Unit) {
    val sessions = LocalSpace.current.sessions
    val repo = remember(view.session.uuid) { sessions.story(view) }
    val chapter = state.chapter
    val scene = state.scene
    val kind = when {
        scene != null -> StoryKind.Block
        chapter != null -> StoryKind.Scene
        else -> StoryKind.Chapter
    }
    val request = rememberRequest(repo,scene,chapter) {
        when (kind) {
            StoryKind.Block -> repo.blocks(requireNotNull(scene))
            StoryKind.Scene -> repo.scenes(requireNotNull(chapter))
            else -> repo.chapters()
        }
    }
    var edit by remember(kind) { mutableStateOf<Editing?>(null) }
    var actions by remember(kind) { mutableStateOf(false) }
    var append by remember(kind) { mutableStateOf<JsonObject?>(null) }
    var inspected by remember(kind) { mutableStateOf<Long?>(null) }
    var list by remember(kind) { mutableStateOf(false) }
    val action = rememberAction()
    val title = when (kind) {
        StoryKind.Block -> "Блоки сцены"
        StoryKind.Scene -> "Сцены главы"
        else -> "Главы и арки"
    }
    val addLabel = when(kind) {
        StoryKind.Chapter -> "Новая глава"
        StoryKind.Scene -> "Новая сцена"
        else -> "Новый блок"
    }
    Column(Modifier.fillMaxSize()) {
        Feedback(action)
        Loaded(request) { graph ->
            val arcs = graph["arcs"].arrayValue().filterIsInstance<JsonObject>()
            val arc = arcs.find { it.recordId() == state.arcId } ?:
                arcs.find { it.text("id") == view.currentChapter?.text("arcId") } ?: arcs.firstOrNull()
            val parent = scene ?: chapter ?: arc?.recordId()
            val rows = graph[kind.endpoint].arrayValue().filterIsInstance<JsonObject>()
                .filter { kind != StoryKind.Chapter || it.text("arcId") == parent?.toString() }
            val ids = rows.mapTo(mutableSetOf()) { it.recordId() }
            val edges = graph["edges"].arrayValue().filterIsInstance<JsonObject>().filter { row ->
                val (a,b) = row.ends(kind)
                a in ids && b in ids
            }
            fun create() {
                actions = false
                edit = if (parent == null) Editing(StoryKind.Arc) else Editing(kind,parent = parent,order = rows.size)
            }
            fun inspect(row: JsonObject) {
                list = false
                inspected = row.recordId()
            }
            Box(Modifier.fillMaxSize()) {
                if (parent == null || rows.isEmpty()) {
                    Column(Modifier.align(Alignment.Center).padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Kicker("Пустой холст")
                        ShareHeading(if (parent == null) "Создайте первую арку" else title)
                        ShareButton(::create) { Text(if (parent == null) "Новая арка" else addLabel) }
                    }
                } else StoryGraph(kind,rows,edges,state.board(kind,parent),action.busy,::inspect,
                    enter = { row ->
                        when (kind) {
                            StoryKind.Chapter -> state.chapter = row.recordId()
                            StoryKind.Scene -> state.scene = row.recordId()
                            else -> inspect(row)
                        }
                    },
                    applySelection = { ids,status ->
                        action.run {
                            if (status == null) repo.removeNodes(kind,ids) else repo.updateStatus(kind,ids,status)
                            state.board(kind,parent).selected.clear()
                            request.retry()
                            refresh()
                        }
                    }) { positions ->
                    action.run { repo.move(kind,positions); request.retry() }
                }
                Row(Modifier.align(Alignment.TopEnd).padding(8.dp).background(Share.colors.popup,MaterialTheme.shapes.medium)) {
                    if (chapter != null) ShareIconButton({
                        if (scene != null) state.scene = null else state.chapter = null
                    }) { Icon(painterResource(Res.drawable.lucide_arrow_left),"На уровень выше") }
                    ShareIconButton({ actions = true }) { Icon(painterResource(Res.drawable.lucide_ellipsis),"Управление сюжетом") }
                    ShareIconButton(::create) { Icon(painterResource(Res.drawable.lucide_plus),addLabel,tint=Share.colors.highlight) }
                }
            }
            if (actions) ShareDialog(onDismissRequest = { actions = false },title = { ShareHeading(title) },text = {
                Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    if (kind == StoryKind.Chapter) {
                        if (arcs.isNotEmpty()) ChooseRow("Арка",arcs.map { it.text("id") to it.recordTitle() },
                            listOfNotNull(arc?.text("id"))) { state.arcId = it.toLong(); actions = false }
                        ShareTextButton({ actions = false; edit = Editing(StoryKind.Arc) }) { Text("Новая арка") }
                        if (arc != null) ShareTextButton({ actions = false; edit = Editing(StoryKind.Arc,arc) }) {
                            Text("Изменить арку")
                        }
                    }
                    if (parent != null) ShareSecondaryButton(::create) { Text(addLabel) }
                    if (rows.isNotEmpty()) ShareTextButton({ actions = false; list = true }) { Text("Список записей") }
                    ShareTextButton({ actions = false; request.retry() }) { Text("Обновить") }
                    ShareHint("Нажмите на карточку, чтобы открыть подробности. Для переноса удерживайте её и перетаскивайте. Кнопка выбора позволяет переместить сразу несколько записей.")
                }
            },confirmButton = { ShareTextButton({ actions = false }) { Text("Закрыть") } })
            if (list) ShareDialog(onDismissRequest = { list = false },title = { ShareHeading(title) },text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (row in rows) ShareValueRow(row.recordTitle(),row.text("number"),onClick = { inspect(row) })
                }
            },confirmButton = { ShareTextButton({ list = false }) { Text("Закрыть") } })
            val node = rows.find { it.recordId() == inspected }
            if (node != null && parent != null) {
                val nodeId = node.recordId()
                val active = view.currentChapter?.text("id") == nodeId.toString()
                ShareDialog(onDismissRequest = { inspected = null },title = { ShareHeading(node.recordTitle()) },text = {
                    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        node.text("imageUrl").takeIf(String::isNotBlank)?.let {
                            Artwork(it,node.recordTitle(),Modifier.fillMaxWidth().height(150.dp))
                        }
                        chapterLabels[node.text("status")]?.let { ShareHint(it) }
                        val data = node["data"].objectValue()
                        val description = node.text("description").ifEmpty { data.text("text").ifEmpty { data.text("note") } }
                        if (description.isNotBlank()) RichDescription(description)
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            if (kind == StoryKind.Chapter) {
                                ShareButton({ inspected = null; state.chapter = nodeId }) { Text("Сцены") }
                                ShareTextButton({ action.run { sessions.selectChapter(view.session.uuid,nodeId); refresh() } },
                                    enabled = !active && !action.busy) { Text(if (active) "Текущая" else "Сделать текущей") }
                            }
                            if (kind == StoryKind.Scene) ShareButton({ inspected = null; state.scene = nodeId }) { Text("Блоки") }
                            if (kind == StoryKind.Block) ShareTextButton({ append = node }) { Text("В дневник") }
                            ShareTextButton({ inspected = null; edit = Editing(kind,node,parent) }) { Text("Изменить") }
                        }
                        Feedback(action)
                        if (rows.size > 1) key(nodeId,kind) {
                            Links(repo,parent,kind,edges,rows,nodeId,request::retry)
                        }
                    }
                },confirmButton = { ShareTextButton({ inspected = null }) { Text("Закрыть") } })
            }
        }
    }
    append?.let { row ->
        AppendToDiary(view,row,{ append = null }) { append = null; inspected = null }
    }
    edit?.let {
        RecordDialog(repo,it,{ edit = null }) {
            request.retry()
            refresh()
        }
    }
}

@Composable
private fun Links(repo: Story, parent: Long, kind: StoryKind, edges: List<JsonObject>,
    rows: List<JsonObject>, source: Long, refresh: () -> Unit,
) {
    var target by remember { mutableStateOf<Long?>(null) }
    var label by remember { mutableStateOf("") }
    var both by remember { mutableStateOf(false) }
    var removal by remember { mutableStateOf<Long?>(null) }
    val action = rememberAction()
    val names = rows.associate { it.recordId() to it.recordTitle() }
    ShareHeading("Связи")
    edges.forEach { edge ->
        val (a,b) = edge.ends(kind)
        if (a == source || b == source) {
            val direction = if (edge["bidirectional"] == JsonPrimitive(true)) " ↔ " else " → "
            ShareValueRow(names[a].orEmpty() + direction + names[b].orEmpty(), edge.text("label").ifBlank { "Связь" },
                filled = true, onClick = { removal = edge.recordId() })
        }
    }
    removal?.let { id ->
        ShareDialog(onDismissRequest = { removal = null }, title = { ShareHeading("Удалить связь?") },
            text = { Text("Обе записи останутся.") },
            confirmButton = { ShareButton({ action.run { repo.unlink(kind,id); removal = null; refresh() } },
                busy = action.busy, destructive = true) { Text("Удалить") } },
            dismissButton = { ShareTextButton({ removal = null }) { Text("Отмена") } })
    }
    ChooseRow("Куда ведёт", names.filterKeys { it != source }.map { it.key.toString() to it.value },
        listOfNotNull(target?.toString())) { target = it.toLong() }
    if (target != null) {
        ShareLabeledField(label, { label = it.take(160) }, "Подпись")
        ShareValueRow("В обе стороны", if (both) "Да" else "Нет", onClick = { both = !both })
        ShareSecondaryButton({ action.run {
            repo.edge(kind, parent, source, requireNotNull(target), label, both)
            target = null; label = ""; both = false
            refresh()
        } }, enabled = !action.busy) { Text("Добавить связь") }
    }
    Feedback(action)
}

@Composable
internal fun WorldPage(view: SessionView, materials: Boolean, section: StoryKind? = null) {
    val sessions = LocalSpace.current.sessions
    val repo = remember(view.session.uuid) { sessions.story(view) }
    val request = rememberRequest(repo, materials) { if (materials) repo.materials() else repo.world() }
    val kinds = listOf(StoryKind.Location, StoryKind.Npc, StoryKind.Quest)
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val kind = if (materials) StoryKind.Material else section ?: kinds[selected]
    var edit by remember { mutableStateOf<Editing?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    if (!materials && section == null) ScrollTabs(listOf("Локации","Персонажи","Задания"), selected) { selected = it }
    SearchField(search, "Найти запись") { search = it }
    ShareButton({ edit = Editing(kind) }) { Text("Добавить") }
    Loaded(request) { doc ->
        val rows = doc[kind.endpoint].arrayValue().filterIsInstance<JsonObject>()
            .filter { it.recordTitle().contains(search.trim(), true) }
        if (rows.isEmpty()) ShareHint("Записей пока нет.")
        rows.forEach { row ->
            ShareTile(Modifier.fillMaxWidth(), onClick = { edit = Editing(kind, row) }) {
                val url = row.text("imageUrl").ifEmpty { row.text("assetUrl") }
                if (url.isNotBlank() && row.text("kind") != "video") Artwork(url, row.recordTitle(), Modifier.fillMaxWidth().height(132.dp))
                ShareHeading(row.recordTitle())
                for (field in listOf("role", "description", "goal", "condition", "content", "caption")) {
                    row.text(field).takeIf { it.isNotBlank() }?.let { RichDescription(it) }
                }
                val count = row["relations"].arrayValue().size
                if (count > 0) ShareHint("Связей · $count")
            }
        }
    }
    edit?.let { RecordDialog(repo, it, { edit = null }, request::retry) }
}
