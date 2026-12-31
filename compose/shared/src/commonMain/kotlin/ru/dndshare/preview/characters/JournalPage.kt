package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.Journal
import ru.dndshare.data.journalSelection
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

private fun sectionName(section: JsonObject, index: Int): String =
    section.text("title").ifBlank { "Раздел ${index + 1}" }

@Composable
private fun EmptyJournal(campaign: Boolean, manage: Boolean) {
    val hint = when {
        campaign -> "Разделы появятся вместе со встречами в расписании кампании."
        manage -> "Нажмите «Новый раздел», чтобы начать летопись."
        else -> "Разделов пока нет."
    }
    ShareTile(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 20.dp, vertical = 42.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GameIcon(painterResource(Res.drawable.tab_diary), null, size = 30.dp,
                mode = GameIconMode.Tinted, tint = Share.colors.secondary)
            Display("Первая глава ещё впереди",24f)
            Text(hint, color = Share.colors.secondary, fontSize = 13.sp, lineHeight = 18.sp,
                textAlign = TextAlign.Center)
        }
    }
}

@Composable
internal fun JournalPage(
    editor: SheetEditor, repo: Journal, walkthrough: Boolean = false, active: Boolean = true, notes: Boolean = false,
) {
    val state = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val intro: @Composable () -> Unit = {
        if (notes) state.SaveableStateProvider("notes") {
            ShareTile(Modifier.fillMaxWidth()) { PersonalValue(editor,"notes","Заметки",true) }
        }
    }
    if (!active) {
        Page { intro() }
        return
    }
    val character = editor.id
    val owner = editor.owner && !walkthrough
    val sheet = editor.sheet
    val context = sheet.sourceVersionId?.let { GameContext(sheet.sourceId, sheet.sourceName, it, sheet.sourceVersion) }
    val user = LocalSpace.current.user
    val nav = LocalNav.current
    if (user == null) {
        Page {
            intro()
            ShareHint("Войдите, чтобы проверить доступ к дневнику.")
            ShareTextButton({ nav.login() }) { Text("Войти") }
        }
        return
    }
    val action = rememberAction()
    var editing by remember(repo,character) { mutableStateOf(false) }
    var target by remember(repo,character) { mutableStateOf<JsonObject?>(null) }
    val request = rememberForegroundRequest(repo,character,owner,user.id,paused=editing || action.busy || target!=null) {
        repo.forCharacter(character,initialize=owner)
    }
    val remembered = remember(repo, character) { mutableStateMapOf<String, Long>() }
    if (request.value == null) {
        Page { intro(); Feedback(action); Loaded(request) {} }
        return
    }
    Column(Modifier.widthIn(max=1320.dp).fillMaxSize()) {
        val response = request.value ?: return@Column
        val journal = response["journal"].objectValue()
        val uuid = journal.text("uuid")
        val sources = response["sources"].arrayValue().filterIsInstance<JsonObject>()
        val campaigns = sources.filter { it.text("kind") == "session" }
        val personal = sources.firstOrNull { it.text("kind") == "personal" }
        val mayChoose = owner && response["canSelectSource"] == JsonPrimitive(true)
        val campaign = journal.text("kind") == "session"
        val write = !walkthrough && response["canEdit"] == JsonPrimitive(true)
        val manage = write && !campaign
        val sections = journal["sections"].arrayValue().filterIsInstance<JsonObject>()
        val current = journalSelection(sections, remembered[uuid], LocalMedia.current.today())
        val section = sections.getOrNull(current)
        val locked = action.busy || editing || target != null || request.loading
        fun select(next: JsonObject?) {
            if (locked || !mayChoose || next?.text("uuid") == uuid) return
            action.run {
                if (next == null) repo.create(character) else repo.select(character, next.text("uuid"))
                request.retry()
            }
        }
        val prefix: @Composable () -> Unit = {
            intro()
            Feedback(action)
            if (request.failure != null) Loaded(request) {}
            if (journal.isNotEmpty() || mayChoose && campaigns.isNotEmpty())
                ShareTile(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
                    Kicker(if (campaign) "Дневник кампании" else "Разделов · ${sections.size}")
                    Display(journal.text("sessionName").ifBlank { journal.label().ifBlank { "Начало вашей истории" } }, 23f)
                    if (mayChoose && campaigns.isNotEmpty()) {
                        ScrollTabs(listOf("Личный", "Сессии"), if (campaign) 1 else 0) { index ->
                            select(if (index == 0) personal else campaigns.first())
                        }
                        if (!locked && campaign && campaigns.size > 1) {
                            ChooseRow("Кампания", campaigns.map { it.text("uuid") to it.text("sessionName").ifBlank { it.label() } },
                                listOf(uuid)) { value -> campaigns.find { it.text("uuid") == value }?.let { select(it) } }
                        }
                    }
                    if (manage) ShareTextButton({ target = buildJsonObject {} }, enabled = !locked) { Text("+ Новый раздел") }
                    if (sections.size > 1) {
                        ScrollTabs(sections.mapIndexed { i, row ->
                            val n = row["number"].referenceId()?.let { "#$it" } ?: (i+1).toString().padStart(2,'0')
                            "$n · " + sectionName(row, i)
                        }, current) { i ->
                            if (!locked) sections[i]["id"].referenceId()?.let { remembered[uuid] = it }
                        }
                    }
                    if (!write && journal.isNotEmpty()) ShareHint("Только чтение")
                    if (editing) ShareHint("Сохраните или отмените правку, чтобы перейти к другому разделу.")
                }
        }
        if (section == null) {
            Page {
                prefix()
                if (journal.isEmpty()) ShareHint("Нет доступного дневника.")
                else EmptyJournal(campaign,manage)
            }
        } else key(uuid, section.text("id")) {
            JournalEntries(journal,section,write,request::retry,context,prefix,heading = {
                SectionHeading(sectionName(section, current), section["events"].arrayValue().size)
                val date = section.text("date")
                if (date.isNotBlank()) ShareHint(if (campaign) ru.dndshare.data.meetingDate(date) else date)
                if (manage) ShareTextButton({ target = section }, enabled = !locked) { Text("Изменить раздел") }
            }) { editing = it }
        }
        if (manage) target?.let { row ->
            JournalDialog(row, journal, repo, { target = null }) { added ->
                if (added != null) remembered[uuid] = added
                target = null
                request.retry()
            }
        }
    }
}

@Composable
private fun JournalDialog(row: JsonObject,journal: JsonObject,repo: Journal,close: () -> Unit,done: (Long?) -> Unit) {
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
                    if (id == null) {
                        val before = journal["sections"].arrayValue().map { it.objectValue().text("id") }.toSet()
                        val created = repo.addSection(journal.text("uuid"), title, date, requestId)
                        val added = created["journal"].objectValue()["sections"].arrayValue().filterIsInstance<JsonObject>()
                            .lastOrNull { it.text("id") !in before }
                        done(added?.get("id").referenceId())
                    } else {
                        if (removing) repo.deleteSection(journal,id) else repo.section(journal,id,title,date)
                        done(null)
                    }
                }
            },enabled=removing || id==null || title.trim()!=row.text("title") || date.trim()!=row.text("date"),busy=action.busy,destructive=removing) {
                Text(if (removing) "Удалить" else "Сохранить")
            }
        },
        dismissButton={ ShareTextButton(close,enabled=!action.busy) { Text("Отмена") } })
}
