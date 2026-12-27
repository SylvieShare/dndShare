package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun MasterNotice(grant: MasterSheet, saved: SavedSheet, action: Action, offline: Boolean, send: () -> Unit) {
    val nav = LocalNav.current
    var exit by remember(grant) { mutableStateOf<(() -> Unit)?>(null) }
    val pending by rememberUpdatedState(saved.pending || action.busy)
    DisposableEffect(nav, grant) {
        val remove = nav.protectExit { leave ->
            if (pending) exit = leave
            pending
        }
        onDispose { remove() }
    }
    LaunchedEffect(grant, offline) {
        while (!offline && !grant.revoked.value) {
            delay(30000)
            try { grant.verify() } catch (e: Exception) { e.explanation() }
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Режим мастера", color = Share.colors.secondary, fontSize = 12.sp)
        Text(when {
            saved.pending -> "Не сохранено · не закрывайте лист"
            offline -> "Без сети доступен только просмотр"
            else -> "Правки видны игроку"
        }, Modifier.weight(1f), color = Share.colors.secondary, fontSize = 11.sp)
        if (saved.pending && saved.draft.blocked == null && !offline)
            ShareTextButton(send, enabled = !action.busy) { Text("Повторить") }
    }
    exit?.let { leave ->
        if (!pending) LaunchedEffect(leave) { exit = null; leave() }
        else ShareDialog(onDismissRequest = { exit = null },
            text = { Text("Сервер ещё не подтвердил правку. Если закрыть лист, повторить отправку будет нельзя.") },
            confirmButton = { ShareButton({ exit = null }) { Text("Остаться") } },
            dismissButton = { ShareTextButton({ exit = null; leave() }, enabled = !action.busy) { Text("Закрыть лист") } })
    }
}
