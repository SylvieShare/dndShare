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
                    state.applicationResult = receipt.response
                } finally { state.applying = api.pending(id); state.applicationUpdate++ }
            } },enabled = !action.busy) { Text("Получить") }
        }
        Feedback(action)
    }
    state.applicationResult?.let { result ->
        val notices = LocalNotices.current
        var expanded by remember(result) { mutableStateOf(false) }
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
                if (transfers > 0) Text("Передано запросов · $transfers")
                ApplicationSummary(self)
            }
        },confirmButton = { ShareButton(::close) { Text("Готово") } })
    }
}
