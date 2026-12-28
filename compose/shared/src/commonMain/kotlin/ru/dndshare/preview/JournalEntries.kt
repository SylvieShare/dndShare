package ru.dndshare.preview

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.dialogueRows
import ru.dndshare.data.*
import ru.sylvieshare.ui.*

@Composable
internal fun JournalEntries(
    journal: JsonObject,section: JsonObject,write: Boolean,refresh: () -> Unit,
    context: GameContext?, prefix: (@Composable () -> Unit)? = null,
    heading: @Composable ColumnScope.() -> Unit, editing: (Boolean) -> Unit = {},
) {
    val repo = LocalSpace.current.journal
    val entries = remember(section) { section["events"].arrayValue().filterIsInstance<JsonObject>() }
    val ids = remember(entries) { entries.map { it.text("id").toLong() } }
    val sectionId = section.text("id").toLong()
    var editor by remember(sectionId) { mutableStateOf<JsonObject?>(null) }
    var removing by remember(sectionId) { mutableStateOf<JsonObject?>(null) }
    var filter by remember(sectionId) { mutableStateOf("") }
    val filters = remember(entries) {
        val types = entries.mapTo(mutableSetOf()) { it.text("type") }
        listOf("" to "Все") + journalTypes.filterKeys { it in types }.toList()
    }
    val shown = filter.takeIf { selected -> filters.size > 2 && filters.any { it.first == selected } }.orEmpty()
    val action = rememberAction()
    var ordering by remember(sectionId,write,shown) { mutableStateOf(false) }
    val bounds = remember(ids) { mutableMapOf<Int,Rect>() }
    var dragged by remember(ids) { mutableStateOf<Int?>(null) }
    var destination by remember(ids) { mutableStateOf<Int?>(null) }
    val locked = action.busy || editor != null || removing != null || dragged!=null
    SideEffect { editing(locked) }
    DisposableEffect(sectionId) { onDispose { editing(false) } }
    LaunchedEffect(write) { if (!write) { editor = null; removing = null } }
    suspend fun updateFeed(change: suspend () -> Unit) {
        try {
            change()
        } catch (problem: Problem) {
            if (problem.status == 409) refresh()
            throw problem
        }
        refresh()
    }
    fun move(from:Int,to:Int) {
        if (from==to || !write || !ordering || action.busy || shown.isNotBlank()) return
        action.run {
            updateFeed { repo.reorder(journal,sectionId,ids,from,to) }
        }
    }
    val visible = remember(entries,shown) {
        entries.indices.reversed().filter { shown.isBlank() || entries[it].text("type") == shown }
    }
    JournalFeed(visible,ids,prefix,controls = {
        heading()
        if (write) Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            if (ordering) ShareTextButton({ ordering=false },enabled=!locked) { Text("Готово") }
            else ShareSecondaryButton({ action.error = null; editor = buildJsonObject {} },enabled = !locked) { Text("Добавить запись") }
            if (entries.size>1 && !ordering) ShareTextButton({ ordering=true },enabled=!locked && shown.isBlank()) {
                Icon(painterResource(Res.drawable.lucide_list),null,Modifier.size(17.dp))
                Spacer(Modifier.width(5.dp))
                Text("Порядок")
            }
        }
        if (ordering) ShareHint("Удерживайте заголовок и перетащите запись или используйте стрелки.")
        if (entries.isEmpty()) ShareHint("Записей пока нет.")
        if (filters.size > 2) ScrollTabs(filters.map { it.second }, filters.indexOfFirst { it.first == shown }) { i ->
            if (!locked && !ordering) filter = filters[i].first
        }
        if (!locked) Feedback(action)
    }) { index ->
        val row = entries[index]
        if (ordering) DisposableEffect(bounds,index) {
            onDispose { bounds.remove(index) }
        }
        val type = row.text("type")
        val title = row.text("title")
        val region = if (ordering) Modifier.onGloballyPositioned { bounds[index]=it.boundsInRoot() } else Modifier
        val header = if (!ordering || action.busy) Modifier else Modifier.pointerInput(ids,index) {
            var y=0f
            fun reset() { dragged=null; destination=null }
            detectDragGesturesAfterLongPress(
                onDragStart={ y=(bounds[index]?.top ?: 0f)+it.y; dragged=index },
                onDragCancel=::reset,
                onDragEnd={ destination?.let { move(index,it) };reset() },
            ) { change,delta ->
                change.consume()
                y+=delta.y
                destination=bounds.entries.firstOrNull { y in it.value.top..it.value.bottom }?.key
            }
        }
        val tint=if (destination==index || dragged==index) Share.colors.selection else androidx.compose.ui.graphics.Color.Transparent
        TimelineEntry(type,region.background(tint)) {
            Row(Modifier.fillMaxWidth().then(header),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Kicker(journalTypes[type] ?: type) }
                if (write && ordering) {
                    ShareIconButton({ move(index,index+1) },enabled=index<entries.lastIndex && !locked) {
                        Icon(painterResource(Res.drawable.lucide_arrow_up),"Поднять запись",Modifier.size(17.dp))
                    }
                    ShareIconButton({ move(index,index-1) },enabled=index>0 && !locked) {
                        Icon(painterResource(Res.drawable.lucide_arrow_down),"Опустить запись",Modifier.size(17.dp))
                    }
                }
                if (write && !ordering) ShareIconButton({ action.error = null; editor=row },enabled=!locked) {
                    Icon(painterResource(Res.drawable.lucide_pencil),"Изменить запись",Modifier.size(17.dp))
                }
                if (!ordering) JournalAudit(row)
                if (write && !ordering) ShareIconButton({ removing=row },enabled=!locked) {
                    Icon(painterResource(Res.drawable.lucide_trash),"Удалить запись",Modifier.size(17.dp),tint=Share.colors.danger)
                }
            }
            if (title.isNotBlank()) {
                if (type == "newday" || type == "header") Display(title, 23f) else ShareHeading(title)
            }
            if (row.text("desc").isNotBlank()) RichDescription(row.text("desc"))
            if (type == "dialog") {
                val lines = remember(row) { dialogueRows(dialogueForEditor(row)) }
                for (line in lines) DialogueLine(if (line.text("left").isBlank())
                    JsonObject(line + ("left" to JsonPrimitive("Рассказчик"))) else line)
            }
            if (type == "battle") JournalCombatants(row)
            if (type == "quest") {
                val quest = remember(row) { JournalQuest.read(row) }
                QuestProgress(quest, write && !locked && !ordering && quest.valid) { next ->
                    action.run {
                        updateFeed { repo.event(journal, sectionId, row, type, title, row.text("desc"), "", quest = next) }
                    }
                }
            }
        }
    }
    removing?.let { row ->
        ShareDialog(onDismissRequest = { if (!action.busy) removing = null },title = { ShareHeading("Удалить запись?") },
            text = { Column { Text(row.text("title").ifBlank { plain(row.text("desc")).take(200) }); Feedback(action) } },
            confirmButton = { ShareButton({ action.run {
                repo.deleteEntry(journal,row.text("id").toLong())
                removing = null
                refresh()
            } },busy = action.busy,destructive = true) { Text("Удалить") } },
            dismissButton = { ShareTextButton({ removing = null },enabled = !action.busy) { Text("Отмена") } })
    }
    editor?.let { row ->
        val existing = row.isNotEmpty()
        var title by remember(row) { mutableStateOf(row.text("title")) }
        var body by remember(row) { mutableStateOf(row.text("desc")) }
        var type by remember(row) { mutableStateOf(row.text("type").ifBlank { "event" }) }
        var parents by remember(row) { mutableStateOf(emptyList<Long>()) }
        var quest by remember(row) { mutableStateOf(JournalQuest.read(row)) }
        var dialogue by remember(row) { mutableStateOf(dialogueForEditor(row)) }
        var combatants by remember(row) {
            mutableStateOf(row["payload"].objectValue()["combatants"].arrayValue().filterIsInstance<JsonObject>())
        }
        val rows = when (type) {
            "dialog" -> dialogue.filter { it.text("left").isNotBlank() || it.text("right").isNotBlank() }
            "battle" -> combatants
            else -> emptyList()
        }
        val valid = when (type) {
            "quest" -> quest.valid
            "battle" -> rows.all { it.text("name").isNotBlank() || it["itemId"].referenceId() != null }
            else -> true
        }
        val requestId = remember(row,title,body,type,parents,quest,rows) { Uuid.random().toString() }
        val choices = remember(journal) {
            journal["sections"].arrayValue().flatMap { it.objectValue()["events"].arrayValue() }.map {
                val entry = it.jsonObject
                entry.text("id") to entry.text("title").ifBlank { plain(entry.text("desc")).take(90) }.ifBlank { "№"+entry.text("id") }
            }
        }
        fun cancel() {
            if (action.busy) return
            val reload = action.error != null
            action.error = null
            action.conflict = null
            editor = null
            if (reload) refresh()
        }
        FormDialog(onDismissRequest = ::cancel, scrollable = true, title = { ShareHeading(if (existing) "Изменить запись" else "Новая запись") },
            text = { Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if (!existing) {
                    ChooseRow("Тип",journalTypes.toList(),listOf(type)) { type = it }
                    if (choices.isNotEmpty()) ChooseRow("Связать с записями",choices,parents.map { it.toString() }) { value ->
                        val id = value.toLong()
                        parents = if (id in parents) parents-id else parents+id
                    }
                }
                ShareLabeledField(title,{ title = it.take(255) },"Заголовок")
                DescriptionField(body,"Описание",minLines = 4, enabled = !action.busy) { body=it }
                if (type == "dialog") DialogueFields(dialogue) { lines ->
                    dialogue = lines.map { line ->
                        if (line.text("id").isBlank()) JsonObject(line + ("id" to JsonPrimitive(Uuid.random().toString()))) else line
                    }
                }
                if (type == "battle") JournalCombatantFields(context, combatants) { combatants = it }
                if (type == "quest") QuestFields(quest, !action.busy) { quest = it }
                Feedback(action)
            } },
            confirmButton = { ShareButton({ action.run {
                repo.event(journal,sectionId,row.takeIf { existing },type,title,body,requestId,parents,quest,rows)
                if (!existing) filter = ""
                editor = null
                refresh()
            } },enabled = write && valid &&
                (title.isNotBlank() || body.isNotBlank() || rows.isNotEmpty() || type == "quest" && quest.goals.isNotEmpty()),busy = action.busy) { Text("Сохранить") } },
            dismissButton = { ShareTextButton(::cancel,enabled = !action.busy) { Text("Отмена") } })
    }
}
