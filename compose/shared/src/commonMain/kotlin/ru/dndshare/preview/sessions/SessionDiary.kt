package ru.dndshare.preview.sessions

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import kotlin.time.Instant
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

private fun Meeting.shortDate() = date?.split("-")?.reversed()?.joinToString(".") ?: "Без даты"

@Composable
internal fun MeetingSchedule(view: SessionView) {
    val schedule = LocalSpace.current.schedule
    val media = LocalMedia.current
    val request = rememberRequest(view.session.uuid) { schedule.list(view) }
    LaunchedEffect(request) {
        while (true) { delay(12000); if (!request.loading) request.retry() }
    }
    ShareHeading("Встречи")
    Loaded(request) { rows ->
        val groups = MeetingGroups(rows,media.today())
        if (rows.isEmpty()) ShareHint("Встреч пока нет.")
        for ((title,items) in groups.sections) {
            SectionHeading(title,items.size)
            for (row in items) ShareValueRow(row.title,row.shortDate(),filled = title == "Следующая")
        }
    }
}

@Composable
internal fun SessionDiary(view: SessionView, requested: Long?) {
    if (!view.master) return
    val space = LocalSpace.current
    val service = space.schedule
    val media = LocalMedia.current
    val meetings = rememberRequest(view.session.uuid) { service.list(view) }
    val diary = rememberRequest(view.session.uuid) { service.journal(view) }
    val previous = rememberRequest(view.session.uuid) { service.selected(view) ?: 0L }
    val action = rememberAction()
    var selected by rememberSaveable(view.session.uuid,requested) { mutableStateOf(requested) }
    var creating by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Meeting?>(null) }
    var deleting by remember { mutableStateOf<Meeting?>(null) }
    var writing by remember { mutableStateOf(false) }
    val locked = action.busy || writing || creating || editing != null || deleting != null
    fun reload() { meetings.retry(); diary.retry() }
    LaunchedEffect(locked,meetings) {
        if (!locked) while (true) {
            delay(12000)
            if (!meetings.loading && !diary.loading) reload()
        }
    }
    Column(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text("Дневник",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
            ShareTextButton(::reload,enabled=!locked) { Text("Обновить") }
            ShareButton({ creating = true },enabled = !locked && meetings.value != null) { Text("+ Встреча") }
        }
        Feedback(action)
        Loaded(meetings) { rows ->
            val groups = MeetingGroups(rows,media.today())
            val current = rows.firstOrNull { it.id == selected } ?: rows.firstOrNull { it.id == previous.value } ?: groups.preferred
            LaunchedEffect(current?.id,previous.value) {
                if (current != null && previous.value != null) {
                    selected = current.id
                    service.rememberSelection(view,current.id)
                }
            }
            if (current == null) ShareHint("Создайте встречу, чтобы вести записи приключения.")
            else BoxWithConstraints(Modifier.fillMaxSize()) {
                val compact = maxWidth <= 620.dp
                Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    if (!compact) ShareTile(Modifier.width(260.dp).fillMaxHeight(),framed=true) {
                        LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            for ((label,members) in groups.sections) {
                                item { SectionHeading(label,members.size) }
                                items(members,key={ it.id }) { row ->
                                    ShareTile(Modifier.fillMaxWidth(),selected = current == row,
                                        onClick = { selected = row.id },enabled = !locked,color = Share.colors.header,
                                        padding = PaddingValues(10.dp)) {
                                        Text(row.title,color=if (label=="Прошедшие" && current!=row) Share.colors.muted else Share.colors.text)
                                        ShareHint(row.shortDate() + " · записей " + row.entryCount)
                                    }
                                }
                            }
                        }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        if (compact) {
                            if (locked) Text(current.title) else ChooseRow("Встреча",groups.sections.flatMap { group ->
                                group.second.map { it.id.toString() to it.title + " · " + it.shortDate() }
                            },listOf(current.id.toString())) { selected = it.toLong() }
                        }
                        Loaded(diary) { response ->
                            val journal = response["journal"].objectValue()
                            val section = journal["sections"].arrayValue().filterIsInstance<JsonObject>()
                                .firstOrNull { it["occurrenceId"].referenceId() == current.id ||
                                    it["id"].referenceId() == current.sectionId }
                            ShareTile(Modifier.fillMaxWidth().weight(1f),framed=true) {
                                key(current.id) {
                                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                                        verticalArrangement=Arrangement.spacedBy(10.dp)) {
                                        ShareHeading(current.title)
                                        ShareHint(current.shortDate())
                                        FlowRow {
                                            ShareTextButton({ editing = current },enabled = !locked) { Text("Изменить") }
                                            ShareTextButton({ deleting = current },enabled = !locked) { Text("Удалить",color = Share.colors.danger) }
                                        }
                                        if (response["canManage"] == JsonPrimitive(true)) {
                                            val edit = journal["playersCanEdit"] == JsonPrimitive(true)
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text("Игрокам можно редактировать",Modifier.weight(1f))
                                                ShareSwitch(edit,{ enabled -> action.run {
                                                    space.journal.editing(view,journal,enabled)
                                                    diary.retry()
                                                } },enabled = !locked)
                                            }
                                        }
                                        if (section == null) ShareHint("Раздел встречи недоступен. Обновите дневник.")
                                        else JournalEntries(journal,section,response["canEdit"] == JsonPrimitive(true),::reload,sessionContext(view.session)) { writing=it }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (creating || editing != null) {
                MeetingEditor(view,editing,groups.nextNumber,rows,{ creating=false;editing=null }) { saved,number ->
                    meetings.value = saved
                    selected = saved.firstOrNull { it.number==number }?.id
                    creating = false
                    editing = null
                    diary.retry()
                }
            }
            deleting?.let { row ->
                ShareDialog(onDismissRequest={ deleting=null },title={ ShareHeading("Удалить встречу?") },
                    text={ Text(row.title + "\n\nРаздел дневника и все записи этой встречи будут удалены.") },
                    confirmButton={ ShareButton({
                        deleting = null
                        action.run {
                            meetings.value = service.remove(view,row)
                            selected = null
                            diary.retry()
                        }
                    },destructive=true) { Text("Удалить") } },
                    dismissButton={ ShareTextButton({ deleting=null }) { Text("Отмена") } })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MeetingEditor(
    view: SessionView, original: Meeting?, nextNumber: Int,rows: List<Meeting>,close: () -> Unit,
    done: (List<Meeting>,Int) -> Unit,
) {
    val service = LocalSpace.current.schedule
    val today = LocalMedia.current.today()
    val action = rememberAction()
    var number by remember { mutableStateOf((original?.number ?: nextNumber).toString()) }
    var name by remember { mutableStateOf(original?.name.orEmpty()) }
    var date by remember { mutableStateOf(original?.date ?: today) }
    var showDate by remember { mutableStateOf(false) }
    val n = number.toIntOrNull() ?: 0
    val duplicate = rows.any { it.number == n && it.id != original?.id }
    FormDialog(onDismissRequest = { if (!action.busy) close() },
        title = { ShareHeading(if (original == null) "Новая встреча" else "Изменить встречу") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            ShareField(number,{ number = it.filter(Char::isDigit).take(7) },singleLine=true,
                label={ Text("Номер") },keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
            if (duplicate) ShareHint("Номер уже занят.")
            ShareLabeledField(name,{ name = it.take(160) },"Название")
            ShareValueRow("Дата",date.split("-").reversed().joinToString("."),filled=true,onClick={ showDate=true })
            Feedback(action)
        } },
        confirmButton={ ShareButton({
            action.run { done(service.save(view,original,n,name,date),n) }
        },enabled = n in 1..1000000 && name.isNotBlank() && !duplicate,busy=action.busy) { Text("Сохранить") } },
        dismissButton={ ShareTextButton(close,enabled=!action.busy) { Text("Отмена") } })
    if (showDate) {
        val picker = rememberDatePickerState(initialSelectedDateMillis=Instant.parse(date+"T00:00:00Z").toEpochMilliseconds(),
            yearRange=1..9999)
        DatePickerDialog(onDismissRequest={ showDate=false },confirmButton={
            ShareTextButton({
                picker.selectedDateMillis?.let { date=Instant.fromEpochMilliseconds(it).toString().take(10) }
                showDate=false
            },enabled=picker.selectedDateMillis!=null) { Text("Выбрать") }
        },dismissButton={ ShareTextButton({ showDate=false }) { Text("Отмена") } }) {
            DatePicker(picker)
        }
    }
}

@Composable
internal fun AppendToDiary(view: SessionView,item: JsonObject,close: () -> Unit,done: () -> Unit) {
    val schedule = LocalSpace.current.schedule
    val request = rememberRequest(view.session.uuid) { schedule.list(view) }
    val action = rememberAction()
    var target by remember { mutableStateOf<Long?>(null) }
    FormDialog(onDismissRequest = { if (!action.busy) close() },title = { ShareHeading("Добавить в дневник") },
        text = { Column {
            Text(item.recordTitle())
            Loaded(request) { rows ->
                if (rows.isEmpty()) ShareHint("Сначала создайте встречу в дневнике.")
                else ChooseRow("Встреча",rows.map { it.id.toString() to it.title },listOfNotNull(target?.toString())) {
                    target = it.toLong()
                }
            }
            Feedback(action)
        } },
        confirmButton = { ShareButton({ action.run {
            val id = requireNotNull(target)
            schedule.append(view,item.recordId(),id)
            schedule.rememberSelection(view,id)
            done()
        } },enabled = target != null,busy = action.busy) { Text("Добавить") } },
        dismissButton = { ShareTextButton(close,enabled = !action.busy) { Text("Отмена") } })
}
