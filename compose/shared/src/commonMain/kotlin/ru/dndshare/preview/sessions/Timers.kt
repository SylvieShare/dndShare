package ru.dndshare.preview.sessions

import ru.dndshare.preview.*

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.sylvieshare.ui.*

@Composable
internal fun Timers(id: String, repo: Sessions) {
    val request = rememberRequest(id) { repo.timers(id) }
    var name by remember { mutableStateOf("") }
    var seconds by remember { mutableStateOf("60") }
    var broadcast by remember { mutableStateOf(false) }
    val action = rememberAction()
    ShareField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Таймер") })
    ShareField(seconds, { seconds = it.filter(Char::isDigit).take(5) }, Modifier.fillMaxWidth(),
        singleLine = true, label = { Text("Длительность в секундах") })
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Показывать игрокам", Modifier.weight(1f))
        ShareSwitch(broadcast, { broadcast = it })
    }
    ShareButton({ action.run { repo.createTimer(id, name, seconds.toInt(), broadcast); name = ""; request.retry() } },
        enabled = name.isNotBlank() && (seconds.toIntOrNull() ?: 0) in 5..86400, busy = action.busy) { Text("Запустить") }
    Feedback(action)
    Loaded(request) { doc ->
        var elapsed by remember(doc) { mutableIntStateOf(0) }
        LaunchedEffect(doc) { while (true) { delay(1000); elapsed++ } }
        for (row in doc["timers"].arrayValue().map { it.jsonObject }) {
            val paused = row["paused"] == JsonPrimitive(true)
            val left = ((row["remainingMs"].number() + 999) / 1000 - if (paused) 0 else elapsed).coerceAtLeast(0)
            ShareTile(Modifier.fillMaxWidth()) {
                ShareValueRow(row.text("description"), "${left / 60}:" + (left % 60).toString().padStart(2, '0'))
                if (left > 0) ShareTextButton({
                    action.run { repo.pauseTimer(id, row.text("id"), !paused); request.retry() }
                }, enabled = !action.busy) { Text(if (paused) "Продолжить" else "Пауза") }
            }
        }
    }
}
