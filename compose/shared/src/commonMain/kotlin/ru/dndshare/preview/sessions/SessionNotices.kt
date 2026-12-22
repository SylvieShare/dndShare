package ru.dndshare.preview.sessions

import androidx.compose.runtime.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.LiveSession
import ru.dndshare.preview.*

/** Only new or updated events from the current stream, never the history on first connect. */
@Composable
internal fun SessionNotices(session: String?, live: LiveSession, reading: Boolean, open: () -> Unit) {
    val user = LocalSpace.current.user?.id ?: return
    if (session == null) return
    val notices = LocalNotices.current
    val latest by rememberUpdatedState(open)
    val scope = "session:$session:"
    val seen = remember(session, user) { mutableMapOf<String, JsonObject>() }
    var initialized by remember(session, user) { mutableStateOf(false) }
    DisposableEffect(session, user) {
        onDispose { notices.entries.removeAll { it.key?.startsWith(scope) == true } }
    }
    LaunchedEffect(live.events, live.connected, session) {
        if (!live.connected) return@LaunchedEffect
        for (event in live.events) {
            val id = event.text("id")
            if (id.isBlank()) continue
            val previous = seen.put(id, event)
            if (event == previous || reading) continue
            val data = event["data"].objectValue()
            val type = event.text("type")
            val author = event["authorUserId"].referenceId()
            val actor = if (type == "rps_challenge") data["resolvedByUserId"].referenceId() ?: author else author
            if (actor == user) continue
            val recipient = event["recipientUserId"].referenceId() == user
            val pending = data.text("status") in listOf("", "pending", "choosing")
            val direct = type in listOf("chat_message","rps_challenge","item_transfer") &&
                (recipient || author == user)
            if (!direct && event["sessionOwnerUserId"].referenceId() != user) continue
            if (!initialized && !(recipient && pending && type in listOf("item_transfer","rps_challenge"))) continue
            val title = event.text("action").ifBlank { "Событие сессии" }
            val message = listOf(event.text("actorName").ifBlank { event.text("authorName") },
                data.text("message").ifBlank { data.label() },
                when (data.text("status")) {
                    "pending" -> "Ожидает решения"
                    "accepted" -> "Принято"
                    "rejected" -> "Отклонено"
                    else -> ""
                }).filter(String::isNotBlank).joinToString(" · ")
            notices.post(AppNotice(title, message, key = scope + id,
                duration = if (type == "item_transfer") 10000 else 6000,
                action = "Открыть", open = { latest() }))
        }
        seen.keys.retainAll(live.events.map { it.text("id") }.toSet())
        initialized = true
    }
}
