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
    review: SheetReview, action: Action, change: (SheetReview?) -> Unit, apply: () -> Unit,
) {
    ShareDialog(
        onDismissRequest = { if (!action.busy) change(null) },
        title = { ShareHeading(if (review.finished) "Проверка изменений" else "Какую правку оставить?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (review.finished) {
                    Text("К отправке · " + review.retainedCount)
                    Text("Пропущено или уже сохранено · " + review.skippedCount)
                    ShareHint("После подтверждения лист получит новые данные. Прежняя история отмены на устройстве сбросится.")
                } else {
                    if (review.rejected) ShareHint("Сервер отклонил эту операцию. Проверьте значения перед повторной отправкой.")
                    else ShareHint("Независимые изменения сохранятся автоматически. Выбор касается всей операции.")
                    for (field in review.differences) {
                        ShareHeading(changePath(field.path))
                        ShareHint("На устройстве")
                        Text(field.local.changeDescription())
                        ShareHint("На сервере")
                        Text(field.server.changeDescription())
                    }
                    if (!review.canKeep) {
                        ShareHint("Запись изменилась целиком. Можно пропустить эту операцию или закрыть окно и сохранить черновик.")
                    }
                }
                Feedback(action)
            }
        },
        confirmButton = {
            if (review.finished) ShareButton(apply, busy = action.busy) { Text("Применить") }
            else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (review.canKeep) ShareButton({ change(review.choose(true)) }) { Text(if (review.rejected) "Отправить повторно" else "Оставить мою правку") }
                ShareSecondaryButton({ change(review.choose(false)) }) { Text(if (review.rejected) "Пропустить правку" else "Оставить на сервере") }
            }
        },
        dismissButton = { ShareTextButton({ change(null) }, enabled = !action.busy) { Text("Отмена") } },
    )
}
