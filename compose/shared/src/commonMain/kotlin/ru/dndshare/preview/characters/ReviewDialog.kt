package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun ReviewDialog(
    review: SheetReview, action: Action, refreshed: Boolean, change: (SheetReview?) -> Unit, apply: () -> Unit,
) {
    ShareDialog(
        onDismissRequest = { if (!action.busy) change(null) },
        title = { ShareHeading(if (review.finished) "Проверка изменений" else "Какую правку оставить?") },
        text = {
            val scroll = rememberScrollState()
            LaunchedEffect(review) { scroll.scrollTo(0) }
            Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (refreshed) ShareHint("Лист изменился. Сравнение обновлено, предыдущий выбор сброшен.")
                if (review.finished) {
                    Text("К отправке · " + review.retainedCount)
                    Text("Пропущено или уже сохранено · " + review.skippedCount)
                    ShareHint("После подтверждения лист получит новые данные. Прежняя история отмены на устройстве сбросится.")
                } else {
                    if (review.lostSession) ShareHint(if (review.canKeep)
                        "Сессия недоступна. Можно сохранить изменение в листе без записи в хронику."
                        else "Сессия недоступна. Пропустите операцию или закройте окно, чтобы сохранить черновик.")
                    else if (review.rejected) ShareHint("Сервер отклонил эту операцию. Проверьте значения перед повторной отправкой.")
                    else ShareHint("Независимые изменения сохранятся автоматически. Выбор касается всей операции.")
                    for (field in review.differences) {
                        ReviewValues(field)
                    }
                    if (!review.canKeep && !review.lostSession) {
                        ShareHint("Запись изменилась целиком. Можно пропустить эту операцию или закрыть окно и сохранить черновик.")
                    }
                }
                Feedback(action)
            }
        },
        confirmButton = {
            if (review.finished) ShareButton(apply, busy = action.busy) { Text("Применить") }
            else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (review.canKeep) ShareButton({ change(review.choose(true)) }) { Text(when {
                    review.lostSession -> "Сохранить без хроники"
                    review.rejected -> "Отправить повторно"
                    else -> "Оставить мою правку"
                }) }
                ShareSecondaryButton({ change(review.choose(false)) }) { Text(if (review.rejected) "Пропустить правку" else "Оставить на сервере") }
            }
        },
        dismissButton = { ShareTextButton({ change(null) }, enabled = !action.busy) { Text("Отмена") } },
    )
}

@Composable
private fun ReviewValues(field: FieldDifference) {
    var source by remember(field) { mutableStateOf(false) }
    val local = remember(field) { historyValue(field.local) }
    val server = remember(field) { historyValue(field.server) }
    val markup = field.local.changeDescription() != local || field.server.changeDescription() != server
    ShareHeading(changePath(field.path))
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ShareHint("На устройстве")
        Text(if (source) field.local.changeDescription() else local, color = Share.colors.text)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ShareHint("На сервере")
        Text(if (source) field.server.changeDescription() else server, color = Share.colors.text)
    }
    if (markup) {
        if (local == server && field.local != field.server)
            ShareHint("Текст совпадает. Различия видны в разметке.")
        ShareTextButton({ source = !source }) {
            Text(if (source) "Скрыть разметку" else "Показать разметку")
        }
    }
}
