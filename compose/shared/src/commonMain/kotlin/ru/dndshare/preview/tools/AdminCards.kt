package ru.dndshare.preview.tools

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

private fun JsonObject.stamp(key: String) = text(key).take(16).replace('T',' ')
private fun String.megabytes() = (((toLongOrNull() ?: 0) * 10 / 1048576) / 10.0).toString() + " МБ"

@Composable
internal fun Statistics(doc: JsonObject) {
    for ((key, title) in mapOf("users" to "Пользователи","characters" to "Персонажи",
        "templates" to "Шаблоны","baseItems" to "Общие записи","userItems" to "Личные записи",
        "baseSuggests" to "Общие словари","userSuggests" to "Личные словари","logs" to "Журнал")) {
        if (key in doc) ShareValueRow(title,doc.text(key),filled = true)
    }
    val storage = doc["storage"].objectValue()
    if (storage.isNotEmpty()) {
        ShareHeading("Хранилище")
        ShareValueRow("Всего файлов",storage.text("fileCount"))
        ShareValueRow("Занято",storage.text("usedBytes").megabytes())
        for (row in storage.records("breakdown")) ShareValueRow(row.text("label"),row.text("bytes").megabytes())
        if (storage["unknownFileCount"].number() > 0) ShareHint("Неизвестный размер · " + storage.text("unknownFileCount"))
    }
}

@Composable
internal fun UserCard(row: JsonObject,service: Administration,ask: (AdminOperation) -> Unit) {
    val login = row.text("login")
    val roles = row["roles"].arrayValue().map { it.jsonPrimitive.content }
    var expanded by remember { mutableStateOf(false) }
    ShareTile(Modifier.fillMaxWidth(),onClick = { expanded = !expanded }) {
        Text(login,style = MaterialTheme.typography.titleMedium)
        ShareHint("№" + row.text("id") + " · " + row.stamp("createdAt"))
        ShareHint(roles.joinToString { accountRoles[it] ?: it }.ifBlank { "Пользователь" })
        if (expanded) {
            for ((code,title) in accountRoles) {
                val enable = code !in roles
                ShareValueRow(title,if (enable) "Выдать" else "Снять",onClick = {
                    ask(AdminOperation(if (enable) "Выдать роль?" else "Снять роль?",
                        "$login · $title",true) { service.role(row.numberId(),code,enable) })
                })
            }
            ShareTextButton({
                ask(AdminOperation("Сменить пароль?",login,true,true) { password ->
                    service.password(row.numberId(),password)
                })
            }) { Text("Сменить пароль") }
        }
    }
}

@Composable
internal fun LogCard(row: JsonObject,service: Administration,ask: (AdminOperation) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ShareTile(Modifier.fillMaxWidth(),onClick = { expanded = !expanded }) {
        Text(row.text("type").ifBlank { "Запись" } + " · " + row.stamp("createdAt"))
        ShareHint(row.text("path"))
        Text(row.text("desc"),maxLines = if (expanded) Int.MAX_VALUE else 3)
        if (expanded) {
            row.text("trace").takeIf { it.isNotBlank() }?.let { ShareHint(it) }
            ShareTextButton({
                ask(AdminOperation("Удалить запись?","№" + row.text("id"),true) { service.deleteLog(row.numberId()) })
            }) { Text("Удалить",color = Share.colors.danger) }
        }
    }
}

@Composable
internal fun RunCard(row: JsonObject,service: Administration,ask: (AdminOperation) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ShareTile(Modifier.fillMaxWidth(),onClick = { expanded = !expanded }) {
        val status = row.text("status")
        Text(row.text("name"))
        ShareHint("№" + row.text("id") + " · " + row.stamp("startedAt") + " · " + when (status) {
            "RUNNING" -> "Выполняется"
            "SUCCESS","DONE","SUCCEEDED" -> "Завершена"
            "FAILED" -> "Ошибка"
            "CANCELLED" -> "Отменена"
            else -> status
        })
        val total = row.text("total").toLongOrNull() ?: 0L
        if (total > 0) {
            val current = row.text("current").toLongOrNull() ?: 0L
            LinearProgressIndicator({ (current.toFloat()/total).coerceIn(0f,1f) },Modifier.fillMaxWidth())
            ShareHint("$current / $total")
        }
        row.text("message").takeIf { it.isNotBlank() }?.let { Text(it) }
        row.text("error").takeIf { it.isNotBlank() }?.let { Text(it,color = Share.colors.danger) }
        if (expanded) row["result"]?.takeUnless { it is JsonNull }?.let { ShareHint(it.toString()) }
        if (status == "RUNNING") ShareTextButton({
            ask(AdminOperation("Остановить задачу?",row.text("name"),true) { service.cancel(row.numberId()) })
        }) { Text("Остановить") }
    }
}
