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
    val rollPending by grant.rollPending.collectAsState()
    val pending by rememberUpdatedState(saved.pending || action.busy || rollPending)
    DisposableEffect(nav, grant) {
        val remove = nav.protectExit { leave ->
            if (pending) exit = leave
            pending
        }
        onDispose { remove() }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Режим мастера", color = Share.colors.secondary, fontSize = 12.sp)
        Text(when {
            rollPending -> "Ожидается результат броска"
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
            text = { Text(if (rollPending) "Результат броска ещё не получен. Если закрыть лист, запросить его повторно будет нельзя."
                else "Сервер ещё не подтвердил правку. Если закрыть лист, повторить отправку будет нельзя.") },
            confirmButton = { ShareButton({ exit = null }) { Text("Остаться") } },
            dismissButton = { ShareTextButton({ exit = null; leave() }, enabled = !action.busy) { Text("Закрыть лист") } })
    }
}

@Composable
internal fun WatchMasterSheet(grant: MasterSheet, saved: SavedSheet, offline: Boolean, busy: Boolean, refresh: () -> Unit) {
    val sessions = LocalSpace.current.sessions
    val rolling by grant.rollPending.collectAsState()
    val writable = !busy && !saved.pending && !offline && !rolling
    val stream = remember(sessions,grant) { sessions.live(grant.room) }
    val live by stream.collectAsState(LiveSession())
    var remote by remember(grant) { mutableLongStateOf(0L) }
    LaunchedEffect(grant,live.participants,live.revoked) {
        try { remote = grant.observe(live) ?: 0L }
        catch (error: Problem) { if (!grant.revoked.value) throw error }
    }
    RefreshLiveSheet(grant, live, remote, saved.sheet.version, writable && !grant.revoked.value, refresh)
    LaunchedEffect(grant, offline) {
        while (!offline && !grant.revoked.value) {
            delay(30000)
            try { grant.verify() } catch (e: Exception) { e.explanation() }
        }
    }
}
