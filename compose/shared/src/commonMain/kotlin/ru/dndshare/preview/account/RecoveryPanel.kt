package ru.dndshare.preview.account

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun RecoveryPanel(service: Recovery,close: () -> Unit) {
    val request = rememberRequest(service) { service.list() }
    val action = rememberAction()
    var selected by remember { mutableStateOf<PriorItem?>(null) }
    ShareDialog(onDismissRequest = { if (!action.busy) close() },
        title = { ShareHeading("Перенос правок") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Проверяем только журнал этого аккаунта на устройстве. Серверные данные уже доступны после входа.")
                Loaded(request) { rows ->
                    if (rows.isEmpty()) ShareHint("Локальных правок прежнего клиента в этом хранилище нет. Отдельная установка Preview не видит данные другого приложения или сайта.")
                    else for (item in rows) {
                        ShareTile(Modifier.fillMaxWidth(),color = Share.colors.raised) {
                            Text(item.type.title,style = MaterialTheme.typography.titleMedium)
                            if (item.id.isNotBlank()) ShareHint("${item.id} · ${item.sourceLabel}")
                            if (item.available) {
                                ShareHint("Версия ${item.version} · правок ${item.operations}")
                                if (item.fields.isNotEmpty()) Text(item.fields.map(::fieldName).distinct().joinToString(", "))
                                ShareSecondaryButton({ selected = item },enabled = !action.busy && !request.loading) {
                                    Text("Проверить и перенести")
                                }
                            } else if (item.synchronized) {
                                Text(item.reason.orEmpty(),color=Share.colors.success)
                                ShareHint("Откройте документ, чтобы увидеть обновлённые данные.")
                            } else ShareHint(item.reason.orEmpty())
                        }
                    }
                }
                if (action.error==null || request.value.orEmpty().none { it.reason==action.error }) Feedback(action)
            }
        },
        confirmButton = { ShareTextButton(close,enabled = !action.busy) { Text("Закрыть") } },
        dismissButton = { ShareTextButton({ action.error=null; request.retry() },enabled = !request.loading && !action.busy) { Text("Обновить") } })
    selected?.let { row ->
        ShareDialog(onDismissRequest = { selected = null },
            title = { ShareHeading("Синхронизировать правки?") },
            text = { Text(row.type.title + " · " + row.id + " · " + row.sourceLabel +
                "\n\nЗакройте прежний редактор. Изменения будут отправлены на сервер после сверки документа. При расхождении клиент остановится. Исходный журнал останется на устройстве.") },
            confirmButton = { ShareButton({
                selected = null
                action.run {
                    try {
                        service.synchronize(row)
                    } finally {
                        request.retry()
                    }
                }
            }) { Text("Синхронизировать") } },
            dismissButton = { ShareTextButton({ selected = null }) { Text("Отмена") } })
    }
}


private fun fieldName(path: String): String = when (val key = path.removePrefix("values / ").substringBefore(" / ")) {
    "notes" -> "Заметки"
    "hp" -> "Хиты"
    "items" -> "Инвентарь"
    "name" -> "Название"
    "spells" -> "Заклинания"
    "document" -> "Разметка карты"
    "routes" -> "Маршруты"
    "state" -> "Состояние карты"
    "combatants" -> "Участники боя"
    else -> key
}
