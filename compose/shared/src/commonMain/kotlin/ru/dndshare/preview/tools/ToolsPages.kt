package ru.dndshare.preview.tools

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal data class AdminOperation(
    val title: String, val detail: String, val destructive: Boolean = false, val password: Boolean = false,
    val submit: suspend (String) -> Unit,
)

internal fun JsonObject.records(field: String) = get(field).arrayValue().filterIsInstance<JsonObject>()
internal fun JsonObject.numberId() = text("id").toLong()
internal fun JsonObject.yes(key: String) = get(key) == JsonPrimitive(true)

@Composable
internal fun AdminPage() {
    val service = LocalSpace.current.administration
    val sections = service.sections
    if (sections.isEmpty()) return
    if (service.admin) ClientIssueButton()
    val navState = LocalNav.current
    val requested = navState.current.substringAfter("?tab=","stats")
    val index = sections.indexOfFirst { it.route == requested }.coerceAtLeast(0)
    val section = sections[index]
    fun choose(i: Int) { navState.go("/admin?tab=" + sections[i].route) }
    var offset by remember(section) { mutableIntStateOf(0) }
    var query by remember(section) { mutableStateOf("") }
    var filter by remember(section) { mutableStateOf("") }
    var operation by remember(section) { mutableStateOf<AdminOperation?>(null) }
    val request = rememberRequest(section,offset,service) { service.load(section,offset) }
    val action = rememberAction()
    val wide = LocalWindow.current != ShareWindow.Phone && sections.size>1
    val summary = section==AdminSection.Stats || section==AdminSection.Gallery
    val nav: @Composable () -> Unit = {
        val labels = sections.map { it.title }
        if (wide) {
            Column(Modifier.width(208.dp).background(Share.colors.surface,MaterialTheme.shapes.medium)
                .border(1.dp,Share.colors.border,MaterialTheme.shapes.medium)
                .verticalScroll(rememberScrollState()).padding(10.dp)) {
                Kicker("Администрирование")
                Spacer(Modifier.height(8.dp))
                labels.forEachIndexed { i,title ->
                    val selected = index==i
                    Row(Modifier.fillMaxWidth().background(if (selected) Share.colors.selection else androidx.compose.ui.graphics.Color.Transparent,
                        MaterialTheme.shapes.small).clickable { choose(i) }.padding(horizontal=12.dp,vertical=11.dp)) {
                        Text(title,color=if (selected) Share.colors.text else Share.colors.secondary,
                            style=MaterialTheme.typography.labelLarge)
                    }
                }
            }
        } else ScrollTabs(labels,index) { choose(it) }
    }
    val poll = section == AdminSection.Reports || section == AdminSection.Jobs &&
        request.value?.records("runs")?.any { it.text("status") == "RUNNING" } == true
    LaunchedEffect(section,poll,request) {
        while (poll) {
            delay(5000)
            if (operation == null && !action.busy && !request.loading) request.retry()
        }
    }
    Row(Modifier.fillMaxSize().padding(if (wide) 20.dp else 0.dp),horizontalArrangement=Arrangement.spacedBy(20.dp)) {
        if (wide) nav()
        val background = if (wide) Modifier.background(Share.colors.header,MaterialTheme.shapes.medium)
            .border(1.dp,Share.colors.border,MaterialTheme.shapes.medium).padding(12.dp) else Modifier
        Column(Modifier.weight(1f).fillMaxHeight().then(background),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            if (!wide) nav()
            if (!summary) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp),verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { SearchField(query,"Поиск") { query = it } }
                ShareTextButton(request::retry,enabled = !request.loading && !action.busy) { Text("Обновить") }
            }
            if (section == AdminSection.Reports) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for ((key,name) in mapOf("" to "Все","waiting" to "Ждут ответа") + reportStatuses) {
                        ShareChip(filter == key,{ filter = key }) { Text(name) }
                    }
                }
            }
            Loaded(request) { doc ->
                val field = when (section) {
                    AdminSection.Stats, AdminSection.Gallery -> ""
                    AdminSection.Users -> "users"
                    AdminSection.Reports -> "reports"
                    AdminSection.Logs -> "logs"
                    AdminSection.Jobs -> "runs"
                }
                val all = doc.records(field)
                val entries = all.filter { row ->
                    val matches = when (filter) {
                        "" -> true
                        "waiting" -> row.yes("waitingForAnswer") || row.yes("waitingForSeriousApproval")
                        else -> row.text("status") == filter
                    }
                    matches && (query.isBlank() || listOf("login","name","id","title","userLogin","description","path","desc",
                        "status","code","message","pageUrl","type").any { row.text(it).contains(query.trim(),true) })
                }
                val sectionMotion = Modifier.sharePageTransition(section, section.ordinal)
                key(section,offset,query,filter) {
                    LazyColumn(Modifier.fillMaxSize().then(sectionMotion),contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (section == AdminSection.Stats) item { Statistics(doc,request::retry) }
                        else if (section == AdminSection.Gallery) item { ComponentGallery() }
                        else {
                            if (section == AdminSection.Jobs) {
                                items(doc.records("jobs").filter { it.text("name").contains(query,true) }) { row ->
                                    ShareTile(Modifier.fillMaxWidth()) {
                                        ShareHeading(row.text("name"))
                                        ShareHint(row.text("description"))
                                        val code = row.text("code")
                                        ShareSecondaryButton({
                                            operation = AdminOperation("Запустить задачу?",row.text("name"),true) { service.start(code) }
                                        },enabled = all.none { it.text("code") == code && it.text("status") == "RUNNING" }) {
                                            Text("Запустить")
                                        }
                                    }
                                }
                                item { SectionHeading("История",entries.size) }
                            }
                            if (section == AdminSection.Logs && all.isNotEmpty()) item {
                                ShareTextButton({
                                    operation = AdminOperation("Очистить весь журнал?",
                                        "Будут удалены все записи, включая скрытые фильтром.",true) { service.deleteLog(null) }
                                }) { Text("Очистить журнал",color = Share.colors.danger) }
                            }
                            if (entries.isEmpty()) item { ShareHint("Нет подходящих записей.") }
                            items(entries,key = { it.numberId() }) { row ->
                                val ask: (AdminOperation) -> Unit = { operation = it }
                                when (section) {
                                    AdminSection.Stats, AdminSection.Gallery -> Unit
                                    AdminSection.Users -> UserCard(row,service,ask)
                                    AdminSection.Reports -> ReportCard(row,service,ask,request::retry)
                                    AdminSection.Logs -> LogCard(row,service,ask)
                                    AdminSection.Jobs -> RunCard(row,service,ask)
                                }
                            }
                            if (section == AdminSection.Reports && service.admin && (offset > 0 || all.size >= 100)) item {
                                Row {
                                    ShareTextButton({ offset -= 100 },enabled = offset > 0) { Text("Назад") }
                                    ShareTextButton({ offset += 100 },enabled = all.size >= 100) { Text("Дальше") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    operation?.let { AdminConfirmation(it,action,{ operation=null },request::retry) }
}

@Composable
internal fun AdminConfirmation(job: AdminOperation,action: Action,dismiss: () -> Unit,refresh: () -> Unit) {
    var password by remember(job) { mutableStateOf("") }
    var repeat by remember(job) { mutableStateOf("") }
    fun cancel() { if (!action.busy) { action.error = null; dismiss() } }
    ShareDialog(onDismissRequest = ::cancel,title = { ShareHeading(job.title) },text = {
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(job.detail)
            if (job.password) {
                ShareField(password,{ password = it.take(256) },singleLine = true,
                    label = { Text("Новый пароль") },visualTransformation = PasswordVisualTransformation())
                ShareField(repeat,{ repeat = it.take(256) },singleLine = true,
                    label = { Text("Повторите пароль") },visualTransformation = PasswordVisualTransformation())
                if (repeat.isNotEmpty() && password != repeat) ShareHint("Пароли не совпадают.")
            }
            Feedback(action)
        }
    },confirmButton = { ShareButton({
        action.run {
            job.submit(password)
            password = ""; repeat = ""; dismiss()
            refresh()
        }
    },destructive = job.destructive,busy = action.busy,
        enabled = !job.password || password.length in 4..256 && password == repeat) { Text("Подтвердить") } },
        dismissButton = { ShareTextButton(::cancel,enabled = !action.busy) { Text("Отмена") } })
}
