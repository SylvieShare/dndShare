package ru.dndshare.preview.music

import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

/** The anonymous screen must never fetch the account's library or persist a signed URL. */
@Composable
internal fun BroadcastPlayer(code: String,revision: Int) {
    val media = LocalMedia.current
    val service = LocalSpace.current.music
    var audible by remember(code) { mutableStateOf(false) }
    var error by remember(code) { mutableStateOf<String?>(null) }
    val deck = remember(code,media) { BroadcastReceiver(media) }
    var observed by remember(deck) { mutableIntStateOf(revision) }
    LaunchedEffect(deck,revision) {
        if (audible && revision != observed) deck.invalidate()
        observed = revision
    }
    DisposableEffect(deck) { onDispose(deck::close) }
    LaunchedEffect(deck,audible) {
        if (!audible) { deck.close(); return@LaunchedEffect }
        try {
            deck.listen({ service.broadcast(code) }) { retry ->
                error = if (retry) "Звук приостановлен. Восстанавливаем связь…" else null
            }
        } catch (e: Exception) {
            error = e.explanation()
            audible = false
        }
    }
    ShareTextButton({ error = null; audible = !audible }) { Text(if (audible) "Выключить звук" else "Включить звук") }
    error?.let { Text(it,Modifier.padding(start=10.dp,end=10.dp,bottom=8.dp)) }
}
