package ru.dndshare.preview.sessions

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.sylvieshare.ui.*
import ru.dndshare.preview.*

@Composable
internal fun StoryPage(view: SessionView, state: StoryCanvasState, refresh: () -> Unit,
                       ready:Boolean, battle:suspend (JsonObject)->Unit) {
    val sessions = LocalSpace.current.sessions
    val repo = remember(view.session) { sessions.story(view) }
    val chapter = state.chapter?.recordId()
    val scene = state.scene?.recordId()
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
            val refs=if (kind==StoryKind.Block) blockReferences(repo,rows) else BlockReferences()
            val ids = rows.mapTo(mutableSetOf()) { it.recordId() }
            val edges = graph["edges"].arrayValue().filterIsInstance<JsonObject>().filter { row ->
                val (a,b) = row.ends(kind)
                a in ids && b in ids
            }
            fun create() {
                actions = false
                val right = if (kind==StoryKind.Block) rows.maxOfOrNull { it.graphPoint().x+2*blockHalfSize(it).x } else null
                edit = if (parent == null) Editing(StoryKind.Arc) else Editing(kind,parent = parent,order = rows.size,afterX=right)
            }
            fun inspect(row: JsonObject) {
                list = false
                inspected = row.recordId()
            }
            if (chapter!=null) StoryTrail(state,::create) { actions=true }
            Box(Modifier.fillMaxSize()) {
                if (parent == null || rows.isEmpty()) {
                    Column(Modifier.align(Alignment.Center).padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Kicker("Пустой холст")
                        ShareHeading(if (parent == null) "Создайте первую арку" else title)
                        ShareButton(::create) { Text(if (parent == null) "Новая арка" else addLabel) }
                    }
                } else StoryGraph(kind,rows,edges,state.board(kind,parent),action.busy || request.loading,::inspect,refs,
                    enter = { row ->
                        when (kind) {
                            StoryKind.Chapter -> state.chapter = row
                            StoryKind.Scene -> state.scene = row
                            else -> edit=Editing(kind,row,parent)
                        }
                    },
                    resize = { id,width ->
                        action.run {
                            val original=graph
                            fun replace(row:JsonObject):JsonObject = JsonObject(original+("items" to JsonArray(
                                rows.map { if(it.recordId()==id) row else it })))
                            val before=rows.first { it.recordId()==id }
                            val pending=replace(JsonObject(before+("width" to JsonPrimitive(width))))
                            request.value=pending
                            try {
                                val saved=repo.resizeBlock(parent,id,width)
                                if (request.value===pending) request.value=replace(saved) else request.retry()
                            } catch (e:Exception) {
                                if (request.value===pending) request.value=original
                                // A lost response can mean a committed edit. Read before any further changes.
                                request.retry()
                                throw e
                            }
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
                if (chapter==null) Row(Modifier.align(Alignment.TopEnd).padding(8.dp).background(Share.colors.popup,MaterialTheme.shapes.medium)) {
                    ShareIconButton({ actions = true }) { Icon(painterResource(Res.drawable.lucide_ellipsis),"Управление сюжетом") }
                    ShareIconButton(::create) { Icon(painterResource(Res.drawable.lucide_plus),addLabel,tint=Share.colors.highlight) }
                }
            }
            if (actions) ShareDialog(onDismissRequest = { actions = false },title = { ShareHeading(title) },text = {
                Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    if (kind == StoryKind.Chapter) {
                        if (arcs.isNotEmpty()) ChooseRow("Арка",arcs.map { it.text("id") to it.recordTitle() },
                            listOfNotNull(arc?.text("id"))) { state.arcId = it.toLong(); actions = false }
                        if (arcs.size>1 && arc!=null) {
                            val index=arcs.indexOf(arc)
                            fun moveArc(delta:Int) {
                                val ids=arcs.map { requireNotNull(it.recordId()) }.toMutableList()
                                ids.add(index+delta,ids.removeAt(index))
                                action.run {
                                    repo.reorderArcs(ids)
                                    state.arcId=arc.recordId()
                                    request.retry()
                                    actions=false
                                }
                            }
                            Row {
                                ShareTextButton({ moveArc(-1) },enabled=index>0 && !action.busy) { Text("Арку выше") }
                                ShareTextButton({ moveArc(1) },enabled=index<arcs.lastIndex && !action.busy) { Text("Арку ниже") }
                            }
                        }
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
                ShareDialog(onDismissRequest = { if(!action.busy) inspected = null },title = { ShareHeading(node.recordTitle()) },text = {
                    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        node.text("imageUrl").takeIf(String::isNotBlank)?.let {
                            Artwork(it,node.recordTitle(),Modifier.fillMaxWidth().height(150.dp))
                        }
                        chapterLabels[node.text("status")]?.let { ShareHint(it) }
                        val data = node["data"].objectValue()
                        val description = node.text("description").ifEmpty { data.text("text").ifEmpty { data.text("note") } }
                        if (kind==StoryKind.Block) BlockContent(node,refs,true)
                        else if (description.isNotBlank()) RichDescription(description)
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            if (kind == StoryKind.Chapter) {
                                ShareButton({ inspected = null; state.chapter = node }) { Text("Сцены") }
                                ShareTextButton({ action.run { sessions.selectChapter(view.session.uuid,nodeId); refresh() } },
                                    enabled = !active && !action.busy) { Text(if (active) "Текущая" else "Сделать текущей") }
                            }
                            if (kind == StoryKind.Scene) ShareButton({ inspected = null; state.scene = node }) { Text("Блоки") }
                            if (kind == StoryKind.Block) {
                                if (node.text("type")=="combat") ShareButton({
                                    action.run { battle(node);inspected=null }
                                },enabled=ready && !action.busy && node.blockEntries().isNotEmpty()) { Text("В бой") }
                                ShareTextButton({ append=node }) { Text("В дневник") }
                                ShareTextButton({
                                    action.run {
                                        val offset=blockHalfSize(node).x*2+30
                                        val copy=JsonObject(node+mapOf(
                                            "positionX" to JsonPrimitive(node.graphPoint().x+offset),
                                            "title" to JsonPrimitive((node.recordTitle()+" · копия").take(200))))
                                        repo.save(kind,parent,null,copy)
                                        inspected=null
                                        request.retry()
                                    }
                                },enabled=!action.busy) { Text("Копировать") }
                            }
                            ShareTextButton({ inspected = null; edit = Editing(kind,node,parent) },enabled=!action.busy) { Text("Изменить") }
                        }
                        Feedback(action)
                        if (rows.size > 1) key(nodeId,kind) {
                            Links(repo,parent,kind,edges,rows,nodeId,request::retry)
                        }
                    }
                },confirmButton = { ShareTextButton({ inspected = null },enabled=!action.busy) { Text("Закрыть") } })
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
