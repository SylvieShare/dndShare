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
import ru.dndshare.data.*
import ru.sylvieshare.ui.*

@Composable
internal fun JournalEntries(
    journal: JsonObject,section: JsonObject,write: Boolean,refresh: () -> Unit,
    editing: (Boolean) -> Unit = {},
) {
    val repo = LocalSpace.current.journal
    val entries = section["events"].arrayValue().filterIsInstance<JsonObject>()
    val ids = entries.map { it.text("id").toLong() }
    val sectionId = section.text("id").toLong()
    var editor by remember(sectionId) { mutableStateOf<JsonObject?>(null) }
    var removing by remember(sectionId) { mutableStateOf<JsonObject?>(null) }
    val action = rememberAction()
    val locked = action.busy || editor != null || removing != null
    LaunchedEffect(locked) { editing(locked) }
    DisposableEffect(sectionId) { onDispose { editing(false) } }
    LaunchedEffect(write) { if (!write) { editor = null; removing = null } }
    if (write) ShareSecondaryButton({ editor = buildJsonObject {} },enabled = !locked) { Text("Добавить запись") }
    if (entries.isEmpty()) ShareHint("Записей пока нет.")
    if (!locked) Feedback(action)
    for ((index,row) in entries.withIndex()) key(ids[index]) {
        val type = row.text("type")
        val title = row.text("title")
        ShareTile(Modifier.fillMaxWidth(),padding=PaddingValues(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Kicker(journalTypes[type] ?: type) }
                if (write && entries.size > 1) {
                    fun move(to: Int) = action.run {
                        repo.reorder(journal,sectionId,ids,index,to)
                        refresh()
                    }
                    ShareIconButton({ move(index-1) },enabled = index > 0 && !locked) { Text("↑") }
                    ShareIconButton({ move(index+1) },enabled = index < entries.lastIndex && !locked) { Text("↓") }
                }
            }
            if (title.isNotBlank()) ShareHeading(title)
            if (row.text("desc").isNotBlank()) RichDescription(row.text("desc"))
            val attribution = listOf(row.text("authorName"),row.text("changedAt").take(16).replace('T',' '))
                .filter(String::isNotBlank).joinToString(" · ")
            if (attribution.isNotBlank()) ShareHint(attribution)
            if (write) Row {
                ShareTextButton({ editor = row },enabled = !locked) { Text("Изменить") }
                ShareTextButton({ removing = row },enabled = !locked) { Text("Удалить",color = Share.colors.danger) }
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
        val requestId = remember(row,title,body,type,parents) { Uuid.random().toString() }
        val choices = remember(journal) {
            journal["sections"].arrayValue().flatMap { it.objectValue()["events"].arrayValue() }.map {
                val entry = it.jsonObject
                entry.text("id") to entry.text("title").ifBlank { plain(entry.text("desc")).take(90) }.ifBlank { "№"+entry.text("id") }
            }
        }
        fun cancel() { if (!action.busy) { action.error = null; editor = null } }
        ShareDialog(onDismissRequest = ::cancel,title = { ShareHeading(if (existing) "Изменить запись" else "Новая запись") },
            text = { Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if (!existing) {
                    ChooseRow("Тип",journalTypes.toList(),listOf(type)) { type = it }
                    if (choices.isNotEmpty()) ChooseRow("Связать с записями",choices,parents.map { it.toString() }) { value ->
                        val id = value.toLong()
                        parents = if (id in parents) parents-id else parents+id
                    }
                }
                ShareLabeledField(title,{ title = it.take(255) },"Заголовок")
                ShareField(body,{ body = it.take(20000) },Modifier.fillMaxWidth(),minLines = 4,maxLines = 10,
                    label = { Text("Описание") })
                Feedback(action)
            } },
            confirmButton = { ShareButton({ action.run {
                repo.event(journal,sectionId,row.takeIf { existing },type,title,body,requestId,parents)
                editor = null
                refresh()
            } },enabled = title.isNotBlank() || body.isNotBlank(),busy = action.busy) { Text("Сохранить") } },
            dismissButton = { ShareTextButton(::cancel,enabled = !action.busy) { Text("Отмена") } })
    }
}
