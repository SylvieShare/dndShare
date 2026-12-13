package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.Journal
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun JournalPage(character: String, repo: Journal, owner: Boolean) {
    val request = rememberRequest(character) { repo.forCharacter(character) }
    val action = rememberAction()
    var target by remember { mutableStateOf<String?>(null) }
    Feedback(action)
    Loaded(request) { response ->
        val journal = response["journal"].objectValue()
        val sources = response["sources"].arrayValue().map { it.jsonObject }
        val write = response["canEdit"] == JsonPrimitive(true)
        if (response["canSelectSource"] == JsonPrimitive(true) && sources.isNotEmpty()) {
            val options = sources.map { it.text("uuid") to it.label() }
            ChooseRow("Дневник", options, listOf(journal.text("uuid"))) {
                action.run { repo.select(character, it); request.retry() }
            }
        }
        if (journal.isEmpty()) {
            if (owner) ShareButton({ action.run { repo.create(character); request.retry() } }, busy = action.busy) {
                Text("Создать личный дневник")
            } else ShareHint("Нет доступного дневника.")
            return@Loaded
        }
        ShareHeading(journal.label())
        if (write && journal.text("kind") != "session") ShareSecondaryButton({ target = "" }) {
            Text("Новый раздел")
        }
        for (raw in journal["sections"].arrayValue()) {
            val section = raw.jsonObject
            val events = section["events"].arrayValue()
            SectionHeading(section.label().ifBlank { "Раздел" }, events.size)
            if (section.text("date").isNotBlank()) ShareHint(section.text("date"))
            for (event in events) {
                val row = event.objectValue()
                ShareTile(Modifier.fillMaxWidth()) {
                    if (row.text("title").isNotBlank()) Text(row.text("title"))
                    ShareHint(plain(row.text("desc")))
                }
            }
            if (write) ShareTextButton({ target = section.text("id") }) { Text("Добавить событие") }
        }
        target?.let { section ->
            JournalDialog(section, journal, repo, { target = null }) { target = null; request.retry() }
        }
    }
}

@Composable
private fun JournalDialog(section: String, journal: JsonObject, repo: Journal, close: () -> Unit, done: () -> Unit) {
    val action = rememberAction()
    val addingSection = section.isEmpty()
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    val requestId = remember(section, title, body) { Uuid.random().toString() }
    ShareDialog(
        onDismissRequest = { if (!action.busy) close() },
        title = { ShareHeading(if (addingSection) "Новый раздел" else "Новое событие") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ShareField(title, { title = it.take(160) }, Modifier.fillMaxWidth(), enabled = !action.busy,
                    singleLine = true, label = { Text("Заголовок") })
                ShareField(body, { body = it.take(if (addingSection) 32 else 20000) }, Modifier.fillMaxWidth(),
                    enabled = !action.busy, singleLine = addingSection, minLines = if (addingSection) 1 else 4,
                    label = { Text(if (addingSection) "Дата" else "Описание") })
                Feedback(action)
            }
        },
        confirmButton = {
            ShareButton({
                action.run {
                    if (addingSection) repo.addSection(journal.text("uuid"), title, body, requestId)
                    else repo.addEvent(journal, section, title, body, requestId)
                    done()
                }
            }, enabled = title.isNotBlank(), busy = action.busy) { Text("Сохранить") }
        },
        dismissButton = { ShareTextButton(close, enabled = !action.busy) { Text("Отмена") } },
    )
}
