package ru.dndshare.preview.sessions

import ru.dndshare.preview.*

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.sylvieshare.ui.*
import kotlin.time.TimeSource

internal class TimerSnapshot(val doc:JsonObject) {
    val origin=TimeSource.Monotonic.markNow()
    val rows=doc["timers"].arrayValue().filterIsInstance<JsonObject>()
    val server=doc.text("serverTime").toLongOrNull()
}

internal class TimerDeck(val view:SessionView,val repo:Sessions,val request:Request<TimerSnapshot>,val action:Action) {
    val id=view.session.uuid
    var listing by mutableStateOf(false)
    var deleting by mutableStateOf<String?>(null)
    fun change(block:suspend Sessions.()->Unit) = action.run {
        repo.block()
        request.retry()
    }
}

@Composable
internal fun rememberTimers(view:SessionView):TimerDeck {
    val repo=LocalSpace.current.sessions
    val action=rememberAction()
    val id=view.session.uuid
    val request=rememberForegroundRequest(repo,id,paused=action.busy) { TimerSnapshot(repo.timers(id)) }
    return remember(request) { TimerDeck(view,repo,request,action) }
}

@Composable
internal fun Timers(deck:TimerDeck) {
    DisposableEffect(deck) {
        deck.listing=true
        onDispose { deck.listing=false }
    }
    val action=deck.action
    val request=deck.request
    var name by remember { mutableStateOf("") }
    var seconds by remember { mutableStateOf("60") }
    var broadcast by remember { mutableStateOf(false) }
    ShareField(name, { name = it.take(160) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Таймер") })
    ShareField(seconds, { seconds = it.filter(Char::isDigit).take(5) }, Modifier.fillMaxWidth(),
        singleLine = true, label = { Text("Длительность в секундах") })
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Показывать игрокам", Modifier.weight(1f))
        ShareSwitch(broadcast, { broadcast = it })
    }
    ShareButton({ deck.change { createTimer(deck.id,name,seconds.toInt(),broadcast); name="" } },
        enabled = name.isNotBlank() && (seconds.toIntOrNull() ?: 0) in 5..86400 &&
            ((request.value?.rows?.size ?: 12)<12), busy = action.busy) { Text("Запустить") }
    Feedback(action)
    Loaded(request) { snapshot ->
        val elapsed=timerElapsed(snapshot)
        for (row in snapshot.rows) key(row.text("id")) {
            ShareTile(Modifier.fillMaxWidth()) {
                TimerContent(deck,row,timerLeft(row,snapshot.server,elapsed))
            }
        }
    }
}
