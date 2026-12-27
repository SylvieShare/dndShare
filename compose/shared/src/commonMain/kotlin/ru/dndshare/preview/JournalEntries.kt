package ru.dndshare.preview

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
    context: GameContext?, editing: (Boolean) -> Unit = {},
) {
    val repo = LocalSpace.current.journal
    val entries = section["events"].arrayValue().filterIsInstance<JsonObject>()
    val ids = entries.map { it.text("id").toLong() }
    val sectionId = section.text("id").toLong()
    var editor by remember(sectionId) { mutableStateOf<JsonObject?>(null) }
    var removing by remember(sectionId) { mutableStateOf<JsonObject?>(null) }
    var filter by remember(sectionId) { mutableStateOf("") }
    val filters = listOf("" to "Все") + journalTypes.filterKeys { type -> entries.any { it.text("type") == type } }.toList()
    val shown = filter.takeIf { selected -> filters.size > 2 && filters.any { it.first == selected } }.orEmpty()
    val action = rememberAction()
    val locked = action.busy || editor != null || removing != null
    LaunchedEffect(locked) { editing(locked) }
    DisposableEffect(sectionId) { onDispose { editing(false) } }
    LaunchedEffect(write) { if (!write) { editor = null; removing = null } }
    if (write) ShareSecondaryButton({ editor = buildJsonObject {} },enabled = !locked) { Text("Добавить запись") }
    if (entries.isEmpty()) ShareHint("Записей пока нет.")
    if (filters.size > 2) ScrollTabs(filters.map { it.second }, filters.indexOfFirst { it.first == shown }) { i ->
        if (!locked) filter = filters[i].first
    }
    if (!locked) Feedback(action)
    for (index in entries.indices.reversed()) {
        val row = entries[index]
        if (shown.isNotBlank() && row.text("type") != shown) continue
        key(ids[index]) {
            val type = row.text("type")
            val title = row.text("title")
            ShareTile(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { Kicker(journalTypes[type] ?: type) }
                    if (write && entries.size > 1 && shown.isBlank()) {
                        fun move(to: Int) = action.run {
                            repo.reorder(journal,sectionId,ids,index,to)
                            refresh()
                        }
                        ShareIconButton({ move(index+1) },enabled = index < entries.lastIndex && !locked) { Text("↑") }
                        ShareIconButton({ move(index-1) },enabled = index > 0 && !locked) { Text("↓") }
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
                    QuestProgress(quest, write && !locked && quest.valid) { next ->
                        action.run {
                            repo.event(journal, sectionId, row, type, title, row.text("desc"), "", quest = next)
                            refresh()
                        }
                    }
                }
                val author = row.text("authorName")
                val changedBy = row.text("changedByName").takeIf { it.isNotBlank() && it != author }
                val attribution = listOf(author, changedBy?.let { "Изменил · $it" }.orEmpty(), row.text("changedAt").take(16).replace('T',' '))
                    .filter(String::isNotBlank).joinToString(" · ")
                if (attribution.isNotBlank()) ShareHint(attribution)
                if (write) Row {
                    ShareTextButton({ editor = row },enabled = !locked) { Text("Изменить") }
                    ShareTextButton({ removing = row },enabled = !locked) { Text("Удалить",color = Share.colors.danger) }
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
        fun cancel() { if (!action.busy) { action.error = null; editor = null } }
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
