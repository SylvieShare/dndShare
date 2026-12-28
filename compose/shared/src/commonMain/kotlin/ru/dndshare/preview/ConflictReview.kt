package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.data.EditConflict
import ru.sylvieshare.ui.*

private val fieldLabels=mapOf("name" to "Название","english" to "Название на английском","value" to "Значение","nameEn" to "Название на английском","description" to "Описание",
    "desc" to "Описание","payload" to "Содержимое","quest" to "Задание","objectives" to "Цели",
    "reward" to "Награда","dialogue" to "Диалог","combatants" to "Участники боя",
    "role" to "Роль","content" to "Содержание","relations" to "Связи","contentSourceIds" to "Книги",
    "kind" to "Вид","title" to "Заголовок","hidden" to "Скрыто","status" to "Статус","notes" to "Заметки")

private fun display(value:JsonElement?) = when(value) {
    null,JsonNull -> "Нет значения"
    is JsonPrimitive -> value.content.ifBlank { "Пустая строка" }
    else -> value.toString()
}

@Composable
internal fun ConflictReview(conflict:EditConflict) {
    var open by remember(conflict) { mutableStateOf(true) }
    ShareTextButton({open=true}) { Text("Сравнить версии") }
    if (open) FormDialog(onDismissRequest={open=false},scrollable=true,
        title={ShareHeading("Запись изменилась")},
        text={
            SelectionContainer {
                Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    ShareHint("Скопируйте нужный текст перед повторным открытием записи. Серверные данные не перезаписаны.")
                    if (conflict.differences.isEmpty()) ShareHint("Изменились версия записи или связанные данные.")
                    for (field in conflict.differences) {
                        ShareTitle(field.path.joinToString(" · ") { fieldLabels[display(it)] ?: display(it) })
                        ShareHint("В вашей форме")
                        Text(display(field.local))
                        ShareHint("На сервере")
                        Text(display(field.server))
                    }
                }
            }
        },
        confirmButton={ShareButton({open=false}){Text("Вернуться к форме")}})
}
