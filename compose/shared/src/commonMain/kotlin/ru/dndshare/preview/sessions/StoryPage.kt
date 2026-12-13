package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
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
internal fun StoryPage(view: SessionView, refresh: () -> Unit) {
    val sessions = LocalSpace.current.sessions
    val repo = remember(view.session.uuid) { sessions.story(view) }
    var arcId by rememberSaveable { mutableStateOf<Long?>(null) }
    var chapter by rememberSaveable { mutableStateOf<Long?>(null) }
    var scene by rememberSaveable { mutableStateOf<Long?>(null) }
    val kind = when {
        scene != null -> StoryKind.Block
        chapter != null -> StoryKind.Scene
        else -> StoryKind.Chapter
    }
    val request = rememberRequest(repo, scene, chapter) {
        when (kind) {
            StoryKind.Block -> repo.blocks(requireNotNull(scene))
            StoryKind.Scene -> repo.scenes(requireNotNull(chapter))
            else -> repo.chapters()
        }
    }
    var edit by remember(kind) { mutableStateOf<Editing?>(null) }
    var showMap by rememberSaveable { mutableStateOf(true) }
    val action = rememberAction()
    val label = when(kind) {
        StoryKind.Block -> "Блоки сцены"
        StoryKind.Scene -> "Сцены главы"
        else -> "Главы и арки"
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (chapter != null) ShareTextButton({ scene = null; chapter = null }) { Text("К главам") }
        if (scene != null) ShareTextButton({ scene = null }) { Text("К сценам") }
        ShareTextButton(request::retry, enabled = !request.loading) { Text("Обновить") }
    }
    ShareHeading(label)
    Feedback(action)
    Loaded(request) { graph ->
        val arcs = graph["arcs"].arrayValue().filterIsInstance<JsonObject>()
        val arc = arcs.find { it.recordId() == arcId } ?: arcs.firstOrNull()
        val parent = scene ?: chapter ?: arc?.recordId()
        if (kind == StoryKind.Chapter) {
            if (arcs.isNotEmpty()) ChooseRow("Арка", arcs.map { it.text("id") to it.recordTitle() },
                listOfNotNull(arc?.text("id"))) { arcId = it.toLong() }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ShareSecondaryButton({ edit = Editing(StoryKind.Arc) }) { Text("Новая арка") }
                if (arc != null) ShareTextButton({ edit = Editing(StoryKind.Arc, arc) }) { Text("Изменить арку") }
            }
        }
        if (parent == null) { ShareHint("Создайте первую арку."); return@Loaded }
        val rows = graph[kind.endpoint].arrayValue().filterIsInstance<JsonObject>()
            .filter { kind != StoryKind.Chapter || it.text("arcId") == parent.toString() }
        val ids = rows.mapTo(mutableSetOf()) { it.recordId() }
        val edges = graph["edges"].arrayValue().filterIsInstance<JsonObject>().filter { row ->
            val (a,b) = row.ends(kind)
            a in ids && b in ids
        }
        var selected by remember(parent, kind) { mutableStateOf<Long?>(null) }
        val node = rows.find { it.recordId() == selected } ?: rows.firstOrNull()
        val addLabel = when(kind) {
            StoryKind.Chapter -> "Новая глава"
            StoryKind.Scene -> "Новая сцена"
            else -> "Новый блок"
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ShareButton({ edit = Editing(kind, parent = parent, order = rows.size) }) { Text(addLabel) }
            if (rows.isNotEmpty()) ShareTextButton({ showMap = !showMap }) { Text(if (showMap) "Список" else "Схема") }
        }
        if (rows.isEmpty()) ShareHint("Здесь пока нет записей.")
        else if (showMap) StoryGraph(kind, rows, edges, node?.recordId(), action.busy,
            choose = { selected = it }, save = { positions ->
                action.run { repo.move(kind, positions); request.retry() }
            })
        else rows.forEach { row ->
            ShareTile(Modifier.fillMaxWidth(), selected = node == row, onClick = { selected = row.recordId() }) {
                Text(row.recordTitle())
                chapterLabels[row.text("status")]?.let { ShareHint(it) }
            }
        }
        if (node != null) {
            val nodeId = node.recordId()
            val active = view.currentChapter?.text("id") == nodeId.toString()
            ShareTile(Modifier.fillMaxWidth()) {
                node.text("imageUrl").takeIf(String::isNotBlank)?.let { Artwork(it,node.recordTitle(),Modifier.fillMaxWidth().height(150.dp)) }
                ShareHeading(node.recordTitle())
                chapterLabels[node.text("status")]?.let { ShareHint(it) }
                val data = node["data"].objectValue()
                val description = node.text("description").ifEmpty { data.text("text").ifEmpty { data.text("note") } }
                if (description.isNotBlank()) RichDescription(description)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (kind == StoryKind.Chapter) {
                        ShareButton({ chapter = nodeId }) { Text("Сцены") }
                        ShareTextButton({ action.run { sessions.selectChapter(view.session.uuid, nodeId); refresh() } },
                            enabled = !active && !action.busy) { Text(if (active) "Текущая" else "Сделать текущей") }
                    }
                    if (kind == StoryKind.Scene) ShareButton({ scene = nodeId }) { Text("Блоки") }
                    ShareTextButton({ edit = Editing(kind, node, parent) }) { Text("Изменить") }
                }
            }
            if (rows.size > 1) key(nodeId, kind) {
                Links(repo, parent, kind, edges, rows, nodeId, request::retry)
            }
        }
    }
    edit?.let {
        RecordDialog(repo, it, { edit = null }) {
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
internal fun WorldPage(view: SessionView, materials: Boolean) {
    val sessions = LocalSpace.current.sessions
    val repo = remember(view.session.uuid) { sessions.story(view) }
    val request = rememberRequest(repo, materials) { if (materials) repo.materials() else repo.world() }
    val kinds = listOf(StoryKind.Location, StoryKind.Npc, StoryKind.Quest)
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val kind = if (materials) StoryKind.Material else kinds[selected]
    var edit by remember { mutableStateOf<Editing?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    if (!materials) ScrollTabs(listOf("Локации","Персонажи","Задания"), selected) { selected = it }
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
