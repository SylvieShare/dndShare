package ru.dndshare.preview.account

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonObject
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun RecoveryPanel(service: Recovery,close: () -> Unit) {
    val request = rememberRequest(service) { service.list() }
    val action = rememberAction()
    var receipt by remember(service) { mutableStateOf<JsonObject?>(null) }
    var selected by remember(service) { mutableStateOf<PriorItem?>(null) }
    val listScroll = rememberScrollState()
    receipt?.let { RedRollDetails(it) { receipt = null } }
    if (selected == null && receipt == null) ShareDialog(onDismissRequest = { if (!action.busy) close() },
        title = { ShareHeading("Перенос правок") },
        text = {
            Column(Modifier.verticalScroll(listScroll),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Здесь собраны правки этого аккаунта на устройстве. Выберите запись для сверки с сервером.")
                Loaded(request) { rows ->
                    if (rows.isEmpty()) ShareHint("Локальных правок прежнего клиента в этом хранилище нет. Отдельная установка Preview не видит данные другого приложения или сайта.")
                    else for (item in rows) {
                        ShareTile(Modifier.fillMaxWidth(),color = Share.colors.raised) {
                            val title = if (item.type == PriorType.RedRoll && item.synchronized) "Бросок RED" else item.type.title
                            Text(title,style = MaterialTheme.typography.titleMedium)
                            if (item.actor != null) ShareHint(item.actor + " · …" + item.id.takeLast(8))
                            else if (item.id.isNotBlank()) ShareHint("${item.id} · ${item.sourceLabel}")
                            if (item.available) {
                                if (item.type == PriorType.RedRoll) {
                                    Text(item.fields.joinToString("\n"))
                                    ShareHint("Версия листа · ${item.version}")
                                } else {
                                    ShareHint("Версия ${item.version} · правок ${item.operations}")
                                    if (item.fields.isNotEmpty()) Text(item.fields.map(::fieldName).distinct().joinToString(", "))
                                }
                                ShareSecondaryButton({ selected = item },enabled = !action.busy && !request.loading) {
                                    Text(if (item.type == PriorType.RedRoll) "Проверить бросок" else "Проверить и перенести")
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
        val roll = row.type == PriorType.RedRoll
        ShareDialog(onDismissRequest = { selected = null },
            title = { ShareHeading(if (roll) "Подтвердить бросок RED?" else "Синхронизировать правки?") },
            text = { Text((if (roll) row.actor.orEmpty() + " · " + row.sourceLabel
                else row.type.title + " · " + row.id + " · " + row.sourceLabel) +
                "\n\n" + if (roll) row.fields.joinToString("\n") +
                    "\n\nЗакройте прежний редактор. Сервер вернёт готовый результат или выполнит бросок сейчас, если ещё не принял его." +
                    (row.warning?.let { "\n\n$it" } ?: "")
                else if (row.archived)
                    "Сверим защищённую копию с сервером. При конфликте остановим перенос. После успешной сверки удалим копию при следующей проверке профиля."
                else "Закройте прежний редактор. Сверим правки с сервером и отправим недостающие. При конфликте перенос остановится. Запись прежнего клиента не изменится.",Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { ShareButton({
                selected = null
                action.run {
                    try {
                        receipt = service.synchronize(row)
                    } finally {
                        request.retry()
                    }
                }
            }) { Text(if (roll) "Подтвердить бросок" else "Синхронизировать") } },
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
