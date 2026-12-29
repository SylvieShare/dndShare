package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal fun RollPanelState.acceptApplication(receipt: ApplicationReceipt) {
    receipt.sessionUuid?.let { chosen = it }
    applicationResult = receipt.response
}

@Composable
internal fun PendingApplication(id: String,editor: SheetEditor,reload: (SavedSheet) -> Unit) {
    val api = LocalSpace.current.applications
    val state = editor.rolls
    val action = rememberAction()
    val pending = rememberRequest(id,api,state.applicationUpdate) { api.pending(id) }
    LaunchedEffect(pending.value) { pending.value?.let { state.applying = it } }
    if (pending.failure!=null) ShareTextButton(pending::retry) { Text("Проверить ожидающие применения") }
    if (pending.value == true) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp),verticalAlignment = Alignment.CenterVertically) {
            ShareHint("Ожидаем результат применения.",Modifier.weight(1f))
            ShareTextButton({ action.run {
                try {
                    val receipt = api.retry(id)
                    reload(receipt.sheet)
                    state.acceptApplication(receipt)
                } finally { state.applying = api.pending(id); state.applicationUpdate++ }
            } },enabled = !action.busy) { Text("Получить") }
        }
        Feedback(action)
    }
    val receipt=state.applicationResult
    var expanded by remember(receipt) { mutableStateOf(false) }
    val rows=receipt?.get("transfers").arrayValue().filterIsInstance<JsonObject>()
    val decisions=observeApplicationRequests(id,state,api,rows,expanded)
    receipt?.let { result ->
        val notices = LocalNotices.current
        fun close() { state.applicationResult = null }
        val self = (result["self"] ?: result["result"]).objectValue()
        val transfer = result["transfer"].objectValue()
        val transfers = result["transfers"].arrayValue().size
        DisposableEffect(result) {
            val message = when {
                transfer.isNotEmpty() -> transfer.text("recipientName").ifBlank { "Передача предмета" }
                transfers > 0 -> "Передано запросов · $transfers"
                "concentration" in result -> result["concentration"].objectValue().text("name").ifBlank { "Концентрация прекращена" }
                else -> self.label().ifBlank { "Применение отмечено на листе" }
            }
            val notice = AppNotice("Результат применения", message, action = "Подробнее", open = { expanded = true })
            notices.post(notice)
            onDispose { notices.dismiss(notice) }
        }
        if (!expanded) return@let
        ShareDialog(onDismissRequest = ::close,title = { ShareHeading("Результат применения") },text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (transfer.isNotEmpty()) ApplicationDecision(transfer)
                else if ("concentration" in result) {
                    val name = result["concentration"].objectValue().text("name")
                    Text(if (name.isBlank()) "Концентрация прекращена." else "Концентрация · $name")
                } else if (self.isEmpty() && transfers == 0) Text("Применение отмечено на листе.")
                if (transfers > 0 && decisions!=null) ApplicationRequests(rows,decisions)
                if (transfers > 0 && self.isNotEmpty()) Kicker("На себя")
                ApplicationSummary(self)
            }
        },confirmButton = { ShareButton(::close) { Text("Готово") } })
    }
}

@Composable
private fun observeApplicationRequests(
    id:String,state:RollPanelState,api:SheetApplications,rows:List<JsonObject>,expanded:Boolean,
):Request<Set<Long>>? {
    val focus=state.visibleConcentration
    if (focus==null && (!expanded || rows.isEmpty())) return null
    val ids=rows.mapNotNull { it["id"].referenceId() }.toSet()
    val pending=rememberRequest(api,id,focus,ids) { api.pendingTargets(id,ids,focus) }
    var previous by remember(pending) { mutableStateOf(ids) }
    val current=pending.value
    // Senders cannot read the recipient's journal. Observe only their own outstanding
    // requests while the spellbook or receipt is visible, including after a restart.
    LaunchedEffect(pending,current) {
        if (current==null) return@LaunchedEffect
        if (!current.containsAll(previous)) state.concentrationRevision++
        previous=current
    }
    // A quick response may set and clear loading within a single frame. An unchanged
    // set must keep polling without depending on an intermediate recomposition.
    if (!current.isNullOrEmpty() && pending.failure==null) LaunchedEffect(pending) {
        while (true) {
            kotlinx.coroutines.delay(5000)
            if (!pending.loading && pending.failure==null && !pending.value.isNullOrEmpty()) pending.retry()
        }
    }
    return pending
}

@Composable
private fun ApplicationRequests(rows:List<JsonObject>,pending:Request<Set<Long>>) {
    val current=pending.value
    Kicker("Запросы · ${rows.size}")
    for (entry in rows) {
        val target = if (entry["addressedToDm"] == JsonPrimitive(true)) "Мастер" else entry.text("recipientName")
        val key = entry["id"].referenceId()
        val status = when {
            entry.text("status") == "accepted" -> "Принято"
            entry.text("status") == "rejected" -> "Отклонено"
            pending.failure != null -> "Статус недоступен"
            current == null -> "Проверяем…"
            key in current -> "Ожидает решения"
            else -> "Запрос закрыт"
        }
        ShareValueRow(target.ifBlank { "Участник" }, status, valueColor = Share.colors.secondary)
    }
    if (pending.failure != null) ShareTextButton(pending::retry) { Text("Обновить запросы") }
}
