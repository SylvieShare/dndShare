package ru.dndshare.data

import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

data class PartyInbox(
    val offers:List<JsonObject> = emptyList(),
    val events:List<JsonObject> = emptyList(),
    val partial:Boolean = false,
) {
    val count get() = offers.size + events.size
}

private fun JsonObject.needsResponse(id:String):Boolean {
    val data=get("data").objectValue()
    val sender=data.text("senderCharUuid")
    val recipient=data.text("recipientCharUuid")
    if (sender==recipient || (id!=sender && id!=recipient)) return false
    return when (text("type")) {
        "chat_message" -> recipient==id
        "rps_challenge" -> when (data.text("status")) {
            "pending" -> recipient==id
            "choosing" -> data[if (id==sender) "senderReady" else "recipientReady"]!=JsonPrimitive(true)
            else -> false
        }
        else -> false
    }
}

/** Fetch pending items independently of unread conversations. A failed endpoint must not hide
 * the other one, and neither source is persisted to the public sheet cache. */
internal suspend fun Transport.partyInbox(id:String,session:String):PartyInbox=coroutineScope {
    val charPath="/char/"+segment(id)
    val room=segment(session)
    suspend fun rows(path:String,key:String):List<JsonObject>? {
        return try {
            json(path)[key].arrayValue().filterIsInstance<JsonObject>()
                .filter { it.text("id").toLongOrNull()?.let { n -> n>0 }==true }.distinctBy { it.text("id") }
        } catch (problem:Problem) {
            if (problem.status in setOf(401,403,404)) throw problem
            null
        }
    }
    val offers=async { rows("$charPath/item-transfers","transfers") }
    val messages=async { rows("$charPath/interactions?sessionUuid=$room","events") }
    val trades=offers.await()
    val events=messages.await()
    if (trades==null && events==null) throw Problem(0,"Не удалось получить события. Повторите загрузку.")
    PartyInbox(
        trades.orEmpty().filter { it.text("recipientCharUuid")==id && it.text("status")=="pending" },
        events.orEmpty().filter { it.needsResponse(id) },trades==null || events==null,
    )
}
