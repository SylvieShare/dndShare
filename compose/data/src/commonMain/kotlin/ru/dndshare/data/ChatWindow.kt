package ru.dndshare.data

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

/** A contiguous, newest-first conversation. IDs are global and need not be consecutive. */
class ChatWindow private constructor(
    private val character:String, private val peer:String,
    val rows:List<JsonObject>, val hasMore:Boolean,
) {
    constructor(character:String,peer:String):this(character,peer,emptyList(),false)

    private fun JsonObject.id()=get("id").referenceId()?.takeIf { it>0 }
        ?: throw Problem(502,"Не удалось определить номер сообщения.")

    private fun page(doc:JsonObject,before:Long?):List<JsonObject> {
        val events=doc["events"] as? JsonArray ?: throw Problem(502,"Не удалось прочитать переписку.")
        val result=events.filterIsInstance<JsonObject>().filter { event ->
            val data=event["data"].objectValue()
            val from=data.text("senderCharUuid")
            val to=data.text("recipientCharUuid")
            event.text("type") in setOf("chat_message","rps_challenge") &&
                ((from==character && to==peer) || (from==peer && to==character)) &&
                (before==null || event.id()<before)
        }.distinctBy { it.id() }.sortedByDescending { it.id() }
        if (result.isEmpty() && (events.isNotEmpty() || doc["hasMore"]==JsonPrimitive(true)))
            throw Problem(502,"Не удалось продолжить переписку. Повторите загрузку.")
        return result
    }

    suspend fun earlier(load:suspend (Long?)->JsonObject):ChatWindow {
        if (!hasMore) return this
        val before=rows.last().id()
        val doc=load(before)
        return ChatWindow(character,peer,rows+page(doc,before),doc["hasMore"]==JsonPrimitive(true))
    }

    /** Fetch up to the loaded boundary after a reconnect, then publish the whole change atomically. */
    suspend fun refresh(changed:Set<Long> = emptySet(),load:suspend (Long?)->JsonObject):ChatWindow {
        val newest=rows.firstOrNull()?.id()
        val boundary=rows.lastOrNull { it.id() in changed }?.id() ?: newest
        val newer=mutableListOf<JsonObject>()
        var cursor:Long?=null
        while (true) {
            currentCoroutineContext().ensureActive()
            val doc=load(cursor)
            val batch=page(doc,cursor)
            newer.addAll(batch)
            if (doc["hasMore"]!=JsonPrimitive(true)) return ChatWindow(character,peer,newer,false)
            cursor=batch.last().id()
            if (boundary==null) return ChatWindow(character,peer,newer,true)
            if (cursor<=boundary) {
                val edge=cursor
                val previous=rows.dropWhile { it.id()>=edge }
                val more=if (cursor<=rows.last().id()) true else hasMore
                return ChatWindow(character,peer,newer+previous,more)
            }
        }
    }
}
