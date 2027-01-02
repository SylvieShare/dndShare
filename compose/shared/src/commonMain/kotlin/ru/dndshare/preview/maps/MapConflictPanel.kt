package ru.dndshare.preview.maps

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import kotlin.math.roundToInt
import ru.dndshare.client.character.sheetValue
import ru.dndshare.client.model.text
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

private fun JsonElement?.description(field: String): String = when (this) {
    null -> "Отсутствует"
    is JsonPrimitive -> if (field=="name") content else when (content) {
        "visible" -> "Открыто"
        "explored" -> "Изучено"
        "hidden" -> "Скрыто"
        "true" -> "Да"
        "false" -> "Нет"
        else -> content
    }
    is JsonObject -> listOfNotNull(
        text("name").ifBlank { null },
        if ("x" in this) "X ${text("x")} · Y ${text("y")}" else null,
        text("note").ifBlank { null },
        (get("points") as? JsonArray)?.let { "Точек — ${it.size}" },
        (get("hidden") as? JsonPrimitive)?.let { if (it.booleanOrNull==true) "Скрыто" else "Открыто" },
    ).joinToString("\n").ifBlank { "Полей — $size" }
    is JsonArray -> "Записей — $size"
}

@Composable
private fun ComparisonValue(label: String, value: JsonElement?, field: String, coordinates:Boolean=false) {
    var details by remember(value) { mutableStateOf(false) }
    ShareHint(label)
    if (coordinates && value is JsonObject) {
        fun percent(key:String)=value.text(key).toDoubleOrNull()?.takeIf(Double::isFinite)?.let {
            ((it*10000).roundToInt()/100.0).toString().replace('.',',')+"%"
        } ?: "—"
        Text("X ${percent("x")} · Y ${percent("y")}")
    } else Text(value.description(field))
    if (value is JsonObject || value is JsonArray) {
        ShareTextButton({ details=!details }) {
            Text(if (details) "Свернуть" else if (coordinates) "Точные координаты" else "Все данные")
        }
        if (details) Text(value.toString())
    }
}

@Composable
internal fun MapConflictPanel(book: CampaignBook, conflict: MapConflict) {
    val remote = conflict.remote
    var choice by remember(conflict.changes,remote.text("revision")) { mutableStateOf<Boolean?>(null) }
    Page {
        ShareHeading("Карта изменилась")
        Text(remote.text("name"))
        ShareHint("Не удалось объединить изменения. Ваша правка сохранена на устройстве.")
        for (change in conflict.changes) {
            ShareTile(Modifier.fillMaxWidth()) {
                val field = (change.path.last() as? JsonPrimitive)?.content.orEmpty()
                val server=sheetValue(remote,change.path)
                val movesPoint=conflict.movesPoint(change)
                fun position(value:JsonElement?):JsonElement? = if (movesPoint && value is JsonObject)
                    JsonObject(value.filterKeys { it=="x" || it=="y" }) else value
                Text(when {
                    movesPoint && (server as? JsonObject)?.get("control")==JsonPrimitive(true) -> "Положение изгиба"
                    movesPoint -> (server as? JsonObject)?.text("name")?.takeIf(String::isNotBlank)?.let { "Положение · $it" } ?: "Положение остановки"
                    else -> when (field) {
                        "name" -> "Название карты"
                        "fog" -> "Туман войны"
                        "defaultVisibility" -> "Видимость по умолчанию"
                        "hidden" -> "Скрыто"
                        "zones" -> "Зоны"
                        "objects" -> "Объекты"
                        else -> if (book.kind == MapBook.World) "Маршрут" else "Элемент карты"
                    }
                })
                SelectionContainer {
                    Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        ComparisonValue("На сервере",position(server),field,movesPoint)
                        if (change.op=="remove") Text("На устройстве удалено")
                        else ComparisonValue("На устройстве",position(change.value),field,movesPoint)
                    }
                }
            }
        }
        if (conflict.canReplace) {
            ShareButton({ choice=true },Modifier.fillMaxWidth(),enabled=book.ready) { Text("Применить мою правку") }
        } else ShareHint("Скопируйте нужные данные перед переходом к версии сервера.")
        ShareSecondaryButton({ choice=false },Modifier.fillMaxWidth(),enabled=book.ready) { Text("Оставить версию сервера") }
        ShareTextButton(book.request::retry,enabled=book.ready) { Text("Обновить") }
    }
    choice?.let { mine ->
        FormDialog(onDismissRequest={ choice=null },
            title={ ShareHeading(if (mine) "Заменить значения на сервере?" else "Удалить местную правку?") },
            text={ Text(if (mine) "Изменятся только показанные поля." else "Останется версия карты с сервера. Отменить удаление нельзя.") },
            dismissButton={ ShareTextButton({ choice=null }) { Text("Отмена") } },
            confirmButton={
                ShareButton({
                    choice=null
                    book.action.run {
                        try {
                            book.request.value=book.service.resolve(book.view,book.kind,conflict,mine)
                        } catch (e: Problem) {
                            book.request.value=null
                            book.request.retry()
                            throw e
                        }
                    }
                },enabled=book.ready,destructive=!mine) { Text(if (mine) "Применить" else "Удалить") }
            })
    }
}
