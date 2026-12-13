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
    val navState = LocalNav.current
    val paths = listOf("stats","users","error-reports","logs","jobs")
    val sectionId = paths.indexOf(navState.current.substringAfter("?tab=","stats"))
    val index = sections.indexOfFirst { it.ordinal == sectionId }.coerceAtLeast(0)
    fun choose(i: Int) { navState.go("/admin?tab=" + paths[sections[i].ordinal]) }
    val section = sections.getOrNull(index) ?: sections.first()
    var offset by remember(section) { mutableIntStateOf(0) }
    var query by remember(section) { mutableStateOf("") }
    var filter by remember(section) { mutableStateOf("") }
    var operation by remember(section) { mutableStateOf<AdminOperation?>(null) }
    val request = rememberRequest(section,offset,service) { service.load(section,offset) }
    val action = rememberAction()
    val nav: @Composable () -> Unit = {
        val labels = sections.map { it.title }
        if (LocalWindow.current == ShareWindow.Desktop && sections.size > 1) {
            Column(Modifier.width(232.dp).fillMaxHeight().background(Share.colors.header).padding(10.dp)) {
                labels.forEachIndexed { i,title ->
                    ShareTile(Modifier.fillMaxWidth(),selected = index == i,onClick = { choose(i) }) { Text(title) }
                    Spacer(Modifier.height(6.dp))
                }
            }
        } else ScrollTabs(labels,sections.indexOf(section)) { choose(it) }
    }
    val poll = section == AdminSection.Reports || section == AdminSection.Jobs &&
        request.value?.records("runs")?.any { it.text("status") == "RUNNING" } == true
    LaunchedEffect(section,poll,request) {
        while (poll) {
            delay(5000)
            if (operation == null && !action.busy && !request.loading) request.retry()
        }
    }
    Row(Modifier.fillMaxSize()) {
        val wide = LocalWindow.current == ShareWindow.Desktop && sections.size > 1
        if (wide) nav()
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!wide) nav()
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp),verticalAlignment = Alignment.CenterVertically) {
                if (section != AdminSection.Stats) Box(Modifier.weight(1f)) {
                    SearchField(query,"Поиск") { query = it }
                } else Box(Modifier.weight(1f)) { ShareHeading(section.title) }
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
                    AdminSection.Stats -> ""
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
                key(section,offset,query,filter) {
                    LazyColumn(Modifier.fillMaxSize(),contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (section == AdminSection.Stats) item { Statistics(doc) }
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
    operation?.let { job ->
        var password by remember(job) { mutableStateOf("") }
        var repeat by remember(job) { mutableStateOf("") }
        fun cancel() { if (!action.busy) { action.error = null; operation = null } }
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
                password = ""; repeat = ""; operation = null
                request.retry()
            }
        },destructive = job.destructive,busy = action.busy,
            enabled = !job.password || password.length in 4..256 && password == repeat) { Text("Подтвердить") } },
            dismissButton = { ShareTextButton(::cancel,enabled = !action.busy) { Text("Отмена") } })
    }
}

@Composable
internal fun reviewCount(): Int? {
    val service = LocalSpace.current.administration
    if (!service.reviewer) return null
    val request = rememberRequest(service) { service.review().records("reports").size }
    LaunchedEffect(request) {
        while (true) {
            delay(5000)
            if (!request.loading) request.retry()
        }
    }
    return request.value
}
