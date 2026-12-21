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
internal fun JournalPage(character: String,repo: Journal,owner: Boolean) {
    val request = rememberRequest(character) { repo.forCharacter(character) }
    val action = rememberAction()
    var target by remember { mutableStateOf<JsonObject?>(null) }
    Feedback(action)
    Loaded(request) { response ->
        val journal = response["journal"].objectValue()
        val sources = response["sources"].arrayValue().map { it.jsonObject }
        val write = response["canEdit"] == JsonPrimitive(true)
        if (response["canSelectSource"] == JsonPrimitive(true) && sources.isNotEmpty()) {
            val options = sources.map { it.text("uuid") to it.label() }
            ChooseRow("Дневник",options,listOf(journal.text("uuid"))) {
                action.run { repo.select(character,it);request.retry() }
            }
        }
        if (journal.isEmpty()) {
            if (owner) ShareTile(Modifier.fillMaxWidth(), enabled = !action.busy, onClick = {
                action.run { repo.create(character); request.retry() }
            }) {
                Kicker("Личный дневник")
                Display("Начало вашей истории", 23f)
                ShareHint(if (action.busy) "Создание…" else "Создать личный дневник")
            } else ShareHint("Нет доступного дневника.")
            return@Loaded
        }
        ShareHeading(journal.label())
        val personal = write && journal.text("kind") != "session"
        if (personal) ShareSecondaryButton({ target=buildJsonObject {} }) { Text("Новый раздел") }
        for (raw in journal["sections"].arrayValue()) key(raw.objectValue().text("id")) {
            val section=raw.jsonObject
            SectionHeading(section.label().ifBlank { "Раздел" },section["events"].arrayValue().size)
            if (section.text("date").isNotBlank()) ShareHint(section.text("date"))
            if (personal) ShareTextButton({ target = section }) { Text("Изменить раздел") }
            JournalEntries(journal,section,write,request::retry)
        }
        target?.let { row ->
            JournalDialog(row,journal,repo,{ target=null }) { target=null;request.retry() }
        }
    }
}

@Composable
private fun JournalDialog(row: JsonObject,journal: JsonObject,repo: Journal,close: () -> Unit,done: () -> Unit) {
    val action = rememberAction()
    val id = row.text("id").toLongOrNull()
    var title by remember { mutableStateOf(row.text("title")) }
    var date by remember { mutableStateOf(row.text("date")) }
    var removing by remember { mutableStateOf(false) }
    val requestId = remember(row,title,date) { Uuid.random().toString() }
    FormDialog(onDismissRequest = { if (!action.busy) close() },
        title = { ShareHeading(if (removing) "Удалить раздел?" else if (id==null) "Новый раздел" else "Изменить раздел") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).imePadding(),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                if (removing) Text("Раздел «$title» будет удалён со всеми записями.")
                else {
                    ShareLabeledField(title,{ title=it.take(160) },"Заголовок")
                    ShareLabeledField(date,{ date=it.take(32) },"Дата")
                    if (id!=null) ShareTextButton({ removing=true }) { Text("Удалить",color=Share.colors.danger) }
                }
                Feedback(action)
            }
        },
        confirmButton = {
            ShareButton({
                action.run {
                    when {
                        id==null -> repo.addSection(journal.text("uuid"),title,date,requestId)
                        removing -> repo.deleteSection(journal,id)
                        else -> repo.section(journal,id,title,date)
                    }
                    done()
                }
            },enabled=removing || title.isNotBlank(),busy=action.busy,destructive=removing) {
                Text(if (removing) "Удалить" else "Сохранить")
            }
        },
        dismissButton={ ShareTextButton(close,enabled=!action.busy) { Text("Отмена") } })
}
