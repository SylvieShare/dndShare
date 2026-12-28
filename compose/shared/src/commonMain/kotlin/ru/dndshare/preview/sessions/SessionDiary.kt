package ru.dndshare.preview.sessions

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import kotlinx.serialization.json.*
import kotlin.time.Instant
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
private fun MeetingRow(row: Meeting, status: String, selected: Boolean = false, count: Int? = null,
                       enabled: Boolean = true, choose: (() -> Unit)? = null) {
    val accent = selected || status=="Сегодня" || status=="Следующая"
    val tone = when {
        accent -> Share.colors.highlight
        status=="Прошла" -> Share.colors.muted
        else -> Share.colors.text
    }
    ShareTile(Modifier.fillMaxWidth(),selected=selected,onClick=choose,enabled=enabled,
        color=if (selected) Share.colors.selection else Share.colors.surface,padding=PaddingValues(10.dp)) {
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
            Text(row.number.toString().padStart(2,'0'),fontSize=13.sp,color=tone,fontWeight=FontWeight.Bold)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                ShareTitle(row.name,style=MaterialTheme.typography.titleMedium.copy(color=tone),fontSize=15.sp,fontWeight=FontWeight.SemiBold)
                Text(meetingDate(row.date,true),fontSize=12.sp,lineHeight=16.sp,color=Share.colors.secondary)
            }
            if (count!=null && count>0) Text(count.toString(),Modifier.background(Share.colors.raised,MaterialTheme.shapes.small)
                .padding(7.dp,3.dp),fontSize=12.sp,color=tone)
        }
    }
}

@Composable
internal fun MeetingSchedule(view: SessionView, guideTarget:String?) {
    val schedule = LocalSpace.current.schedule
    val media = LocalMedia.current
    val request = rememberForegroundRequest(view.session.uuid) {
        val meetings = schedule.list(view)
        meetings to media.today()
    }
    ShareTile(Modifier.fillMaxWidth().guideControl("session-meetings",guideTarget),framed=true) {
        Kicker("Календарь кампании")
        Loaded(request) { (rows,today) ->
            val groups = MeetingGroups(rows,today)
            SectionHeading("Встречи",rows.size)
            if (rows.isEmpty()) ShareHint("Мастер пока не добавил встречи.")
            for ((title,items) in groups.sections) {
                SectionHeading(title,items.size)
                for (row in items) MeetingRow(row,groups.status(row))
            }
        }
    }
}

@Composable
internal fun SessionDiary(view: SessionView, requested: Long?) {
    if (!view.master) return
    val space=LocalSpace.current
    val service=space.schedule
    val media=LocalMedia.current
    val nav=LocalNav.current
    val room=view.session.uuid
    val action=rememberAction()
    var selected by rememberSaveable(room) { mutableStateOf<Long?>(requested) }
    var applied by rememberSaveable(room) { mutableStateOf<Long?>(null) }
    var creating by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Meeting?>(null) }
    var deleting by remember { mutableStateOf<Meeting?>(null) }
    var writing by remember { mutableStateOf(false) }
    val locked=action.busy || writing || creating || editing!=null || deleting!=null
    val request=rememberForegroundRequest(room,paused=locked) { service.book(view) }
    fun select(id: Long?) {
        selected=id
        applied=id
        nav.sessionView(room,"?view=journal"+(id?.let { "&occurrence=$it" } ?: ""))
    }
    Column(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Feedback(action)
        Loaded(request) { book ->
            val rows=book.rows
            val groups=MeetingGroups(rows,media.today())
            val incoming=requested?.takeIf { !locked && it!=applied && rows.any { row -> row.id==it } }
            val current=groups.select(incoming ?: selected ?: book.previous)
            LaunchedEffect(current?.id,requested,locked,book.previous) {
                if (!locked && current!=null) {
                    selected=current.id
                    if (incoming!=null) applied=incoming
                    service.rememberSelection(view,current.id)
                }
            }
            val enabled=!locked && !request.loading && request.failure==null
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val compact=maxWidth<=620.dp
                val schedule: @Composable () -> Unit = {
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        ShareTitle("Встречи",Modifier.weight(1f),fontSize=18.sp,fontWeight=FontWeight.Bold)
                        ShareIconButton(request::retry,enabled=!locked && !request.loading) {
                            Icon(painterResource(Res.drawable.lucide_refresh_cw),"Обновить встречи",Modifier.size(18.dp))
                        }
                        ShareIconButton({ creating=true },enabled=enabled) {
                            Icon(painterResource(Res.drawable.lucide_plus),"Новая встреча",tint=Share.colors.highlight)
                        }
                    }
                    if (current==null) ShareHint("Запланируйте первую встречу.")
                    else if (compact) {
                        ChooseRow("Встреча",groups.sections.flatMap { group ->
                            group.second.map { it.id.toString() to it.title+" · "+meetingDate(it.date,true) }
                        },listOf(current.id.toString())) { if (!locked) select(it.toLong()) }
                    } else LazyColumn(verticalArrangement=Arrangement.spacedBy(5.dp)) {
                        for ((label,members) in groups.sections) {
                            item { SectionHeading(label,members.size) }
                            items(members,key={ it.id }) { row ->
                                MeetingRow(row,groups.status(row),current.id==row.id,book.count(row),!locked) { select(row.id) }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    if (!compact) ShareTile(Modifier.width(260.dp).fillMaxHeight(),framed=true,padding=PaddingValues(12.dp)) { schedule() }
                    Column(Modifier.weight(1f).fillMaxHeight(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                        if (compact) ShareTile(Modifier.fillMaxWidth(),framed=true,padding=PaddingValues(10.dp),gap=6.dp) { schedule() }
                        if (current!=null) key(current.id) {
                            val section=book.section(current)
                            ShareTile(Modifier.fillMaxWidth().weight(1f),framed=true) {
                                val heading: @Composable ColumnScope.() -> Unit = {
                                    MeetingHeader(current,groups.status(current),book,enabled,
                                        { editing=current },{ deleting=current }) { allow ->
                                        action.run { space.journal.editing(view,book.journal,allow);request.retry() }
                                    }
                                    HorizontalDivider(color=Share.colors.border)
                                }
                                if (section==null) Column(Modifier.verticalScroll(rememberScrollState()),
                                    verticalArrangement=Arrangement.spacedBy(12.dp)) {
                                    heading()
                                    ShareHint("Раздел встречи недоступен. Обновите дневник.")
                                } else JournalEntries(book.journal,section,book.response["canEdit"]==JsonPrimitive(true),
                                    request::retry,sessionContext(view.session),heading=heading) { writing=it }
                            }
                        }
                    }
                }
            }
            if (creating || editing!=null) {
                MeetingEditor(view,editing,groups.nextNumber,rows,{ creating=false;editing=null }) { saved,number ->
                    val id=saved.single { it.number==number }.id
                    request.value=MeetingBook(saved,book.response,id)
                    select(id)
                    creating=false
                    editing=null
                    request.retry()
                }
            }
            deleting?.let { row ->
                ShareConfirmation("Удалить встречу?",row.title+"\n\nБудут удалены раздел дневника и его записи · "+book.count(row),
                    "Удалить","Отмена",{ deleting=null },busy=action.busy,destructive=true) {
                    action.run {
                        try {
                            val saved=service.remove(view,row)
                            val next=MeetingGroups(saved,media.today()).preferred?.id
                            request.value=MeetingBook(saved,book.response,next)
                            select(next)
                        } finally { deleting=null;request.retry() }
                    }
                }
            }
        }
    }
}

@Composable
private fun MeetingHeader(row: Meeting,status: String,book: MeetingBook,enabled: Boolean,
                          edit: ()->Unit,remove: ()->Unit,permission: (Boolean)->Unit) {
    var menu by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    val allowed=book.journal["playersCanEdit"]==JsonPrimitive(true)
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Kicker("Встреча №"+row.number,10)
                Text(status,color=if (status in setOf("Сегодня","Следующая")) Share.colors.highlight else Share.colors.secondary,
                    fontWeight=FontWeight.Bold,fontSize=12.sp,lineHeight=15.sp)
            }
            Display(row.name,24f)
            if (!row.date.isNullOrBlank()) ShareHint(meetingDate(row.date))
        }
        if (book.response["canManage"]==JsonPrimitive(true)) ShareIconButton({ settings=true },enabled=enabled) {
            Icon(painterResource(Res.drawable.lucide_settings),"Доступ к дневнику",Modifier.size(19.dp),
                tint=if (allowed) Share.colors.highlight else Share.colors.secondary)
        }
        ShareIconButton({ menu=true },enabled=enabled) { Icon(painterResource(Res.drawable.lucide_ellipsis),"Действия встречи") }
    }
    if (settings) ActionMenu({ settings=false },title={ ShareHeading("Доступ к дневнику") }) {
        Row(Modifier.fillMaxWidth().padding(8.dp),verticalAlignment=Alignment.CenterVertically) {
            Text("Игрокам можно редактировать записи",Modifier.weight(1f))
            ShareSwitch(allowed,{ settings=false;permission(it) },enabled=enabled)
        }
    }
    if (menu) ShareActionMenu({ menu=false }) {
        ShareActionItem("Изменить встречу",enabled=enabled,icon={ Icon(painterResource(Res.drawable.lucide_pencil),null) }) {
            menu=false;edit()
        }
        ShareActionItem("Удалить встречу",enabled=enabled,danger=true,icon={ Icon(painterResource(Res.drawable.lucide_trash),null) }) {
            menu=false;remove()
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
    var date by remember { mutableStateOf(original?.date.orEmpty()) }
    var showDate by remember { mutableStateOf(false) }
    val n = number.toIntOrNull() ?: 0
    val changed = original==null || n!=original.number || name.trim()!=original.name || date!=original.date
    val duplicate = rows.any { it.number == n && it.id != original?.id }
    FormDialog(onDismissRequest = { if (!action.busy) close() },
        title = { ShareHeading(if (original == null) "Новая встреча" else "Изменить встречу") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            ShareLabeledField(number,{ number = it.filter(Char::isDigit).take(7) },"Номер встречи",Modifier.fillMaxWidth(),
                enabled=!action.busy,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
            if (duplicate) ShareHint("Номер уже занят.")
            ShareLabeledField(name,{ name = it.take(160).dropLastWhile { c -> c.isHighSurrogate() } },"Название",enabled=!action.busy)
            ShareValueRow("Дата игры",if (date.isBlank()) "Выберите дату" else meetingDate(date),filled=true,onClick=if (action.busy) null else ({ showDate=true }))
            if (date!=today) ShareTextButton({ date=today },enabled=!action.busy) { Text("Сегодня · "+meetingDate(today,true)) }
            ShareHint("Название и дата встречи появятся в её разделе дневника.")
            Feedback(action)
        } },
        confirmButton={ ShareButton({
            action.run { done(service.save(view,original,n,name,date),n) }
        },enabled = n in 1..1000000 && name.isNotBlank() && !duplicate && date.isNotBlank() &&
            changed,busy=action.busy) {
            Text(if (original==null) "Создать" else "Сохранить")
        } },
        dismissButton={ ShareTextButton(close,enabled=!action.busy) { Text("Отмена") } })
    if (showDate) {
        val picker = rememberDatePickerState(initialSelectedDateMillis=Instant.parse(date.ifBlank { today }+"T00:00:00Z").toEpochMilliseconds(),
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
