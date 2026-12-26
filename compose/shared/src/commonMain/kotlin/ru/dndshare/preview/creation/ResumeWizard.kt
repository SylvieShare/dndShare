package ru.dndshare.preview.creation

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

/** Do not mount the editor (and its autosave) until the two drafts are reconciled. */
@Composable
internal fun ResumeWizard(account: Account, owner: Long, guest: GuestWizard, resume: () -> Unit) {
    val nav = LocalNav.current
    val action = rememberAction()
    var conflict by remember(guest, owner) { mutableStateOf<WizardConflict?>(null) }
    fun receive(previous: WizardConflict?) {
        action.run {
            val result = account.receiveWizard(guest, owner, previous)
            if (nav.guestWizard !== guest) return@run
            if (result == null) resume() else conflict = result
        }
    }
    LaunchedEffect(guest, owner) { receive(null) }
    val existing = conflict
    if (existing != null) {
        ShareDialog(onDismissRequest = { if (!action.busy) resume() },
            title = { ShareHeading("Два черновика персонажа") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("В аккаунте уже есть черновик «" + existing.name.ifBlank { "Без имени" } + "».")
                    Text("Если продолжить с «" + guest.name.ifBlank { "Без имени" } +
                        "», он заменит черновик аккаунта. Если открыть сохранённый, гостевой останется на устройстве.")
                    Feedback(action)
                }
            },
            dismissButton = { ShareTextButton(resume, enabled = !action.busy) { Text("Открыть сохранённый") } },
            confirmButton = { ShareButton({ receive(existing) }, busy = action.busy, destructive = true) {
                Text("Заменить гостевым")
            } })
    } else Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (action.error == null) ShareHint("Открываем черновик…")
        else {
            Feedback(action)
            ShareButton({ receive(null) }, enabled = !action.busy) { Text("Повторить") }
            ShareTextButton(resume, enabled = !action.busy) { Text("Открыть черновик аккаунта") }
        }
    }
}
