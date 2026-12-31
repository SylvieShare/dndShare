package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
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
        text={ ConflictFields(conflict,"Скопируйте нужный текст перед повторным открытием записи. Серверные данные не перезаписаны.") },
        confirmButton={ShareButton({open=false}){Text("Вернуться к форме")}})
}

/** The host supplies dismissal and confirmation. A comparison never opens another dialog. */
@Composable
internal fun ConflictFields(conflict: EditConflict, hint: String) {
    SelectionContainer {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ShareHint(hint)
            if (conflict.differences.isEmpty()) ShareHint("Изменились версия записи или связанные данные.")
            for (field in conflict.differences) {
                HorizontalDivider(color=Share.colors.border)
                ShareTitle(field.path.joinToString(" · ") { fieldLabels[display(it)] ?: display(it) })
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    ShareHint("В вашей форме")
                    Text(display(field.local))
                }
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    ShareHint("На сервере")
                    Text(display(field.server))
                }
            }
        }
    }
}
