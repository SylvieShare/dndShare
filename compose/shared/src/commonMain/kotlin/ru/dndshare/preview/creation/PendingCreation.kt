package ru.dndshare.preview.creation

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

/** A restart, a lost response and a second editor share the same recovery path. */
@Composable
internal fun PendingCreation(checkpoint:WizardCheckpoint<*>,action:Action,missingIcon:(Long?)->Unit={}) {
    val pending by checkpoint.pendingCreation.collectAsState()
    val attempt=pending ?: return
    if (action.busy) return
    val space=LocalSpace.current
    val nav=LocalNav.current
    var discard by remember(attempt) { mutableStateOf(false) }
    val list={ nav.go("/chars") }
    if (discard) {
        ShareConfirmation("Забыть запрос?",
            "Черновик останется. Если персонаж уже появился в списке, новое создание добавит ещё одного.",
            "Забыть запрос","Отмена",{ discard=false },destructive=true) {
            action.run { checkpoint.forgetCreation(attempt) }
        }
        return
    }
    ShareDialog(onDismissRequest=list,title={ ShareHeading("Создание не подтверждено") },
        text={
            Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Text("Проверьте список персонажей. Можно повторить исходный запрос без дубликата. Новые правки останутся в черновике.")
                attempt.invitation?.let { ShareHint("Приглашение · "+it.name) }
                Feedback(action)
                ShareTextButton({ discard=true }) { Text("Забыть запрос") }
            }
        },
        dismissButton={ ShareTextButton(list) { Text("К персонажам") } },
        confirmButton={ ShareButton({
            action.run {
                val created=try { checkpoint.retryCreation(space.characters,attempt) }
                catch (_:UnavailableCharacterIcon) { missingIcon(attempt.iconId);return@run }
                nav.afterCreation(space,created,attempt.invitation)
            }
        }) { Text("Повторить") } })
}
