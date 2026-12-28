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
    LaunchedEffect(reading, session, user) {
        if (reading) notices.entries.removeAll { it.key?.startsWith(scope) == true }
    }
    LaunchedEffect(live.events, live.connected, session, user) {
        if (!live.connected) return@LaunchedEffect
        for (event in live.events) {
            val id = event.text("id")
            if (id.isBlank()) continue
            val previous = seen.put(id, event)
            if (previous != null && sameNotice(previous, event)) continue
            if (previous != null) notices.entries.removeAll { it.key == scope + id }
            if (reading) continue
            val data = event["data"].objectValue()
            val type = event.text("type")
            val author = event["authorUserId"].referenceId()
            val actor = if (type == "rps_challenge") data["resolvedByUserId"].referenceId() ?: author else author
            if (actor == user) continue
            val recipient = event["recipientUserId"].referenceId() == user
            if (type == "money_transfer") {
                if (initialized) moneyNotice(event,user)?.let { text ->
                    notices.post(AppNotice("Передача денег", text, key = scope + id))
                }
                continue
            }
            val pending = data.text("status") in listOf("", "pending", "choosing")
            val direct = when (type) {
                "item_transfer" -> recipient && pending
                "chat_message", "rps_challenge" -> recipient || author == user
                else -> false
            }
            if (!direct && event["sessionOwnerUserId"].referenceId() != user) continue
            if (!initialized && !(recipient && pending && type in listOf("item_transfer","rps_challenge"))) continue
            val title = event.text("action").ifBlank { "Событие сессии" }
            val message = listOf(event.text("actorName").ifBlank { event.text("authorName") },
                if (type == "item_transfer") transferContent(data)
                else data.text("message").ifBlank { data.label() },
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

internal fun sameNotice(previous: JsonObject, current: JsonObject): Boolean =
    previous["type"] == current["type"] && previous["action"] == current["action"] &&
        previous["data"] == current["data"]

internal fun moneyNotice(event: JsonObject, viewer: Long): String? {
    if (event.text("type") != "money_transfer" || event["authorUserId"].referenceId() == viewer) return null
    if (event["recipientUserId"].referenceId() != viewer && event["sessionOwnerUserId"].referenceId() != viewer) return null
    val data = event["data"].objectValue()
    val amount = data["amount"].referenceId()?.takeIf { it in 1..MAX_WALLET_AMOUNT } ?: return null
    val parties = listOf(data.text("senderName"),data.text("recipientName")).filter(String::isNotBlank)
    return listOf(parties.joinToString(" → "), "$amount " + data.text("currencyName").ifBlank { "монет" })
        .filter(String::isNotBlank).joinToString(" · ")
}

internal fun transferContent(data: JsonObject): String {
    val name = data["source"].objectValue().text("name").ifBlank { data.text("itemName") }
    val count = data["count"].number(1)
    return if (name.isNotBlank() && count > 1) "$name × $count" else name
}
