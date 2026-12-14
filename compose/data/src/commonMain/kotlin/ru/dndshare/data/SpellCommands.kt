package ru.dndshare.data

import kotlinx.coroutines.sync.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

@Serializable
internal enum class CastingAction(val endpoint: String) { Cast("spell-cast"), Concentrate("concentration") }

@Serializable
private data class CastingRequest(val action: CastingAction,val body: JsonObject)

data class CastReceipt(val response: JsonObject,val sheet: SavedSheet)

/** Casting and concentration share a version guard and a single pending request per sheet. */
class SpellCommands internal constructor(
    private val http: Transport,private val local: LocalStore,private val sheets: Characters,
) {
    private val gate = Mutex()
    private val queue = DocumentQueue(local,"spell-requests")
    private fun key(id: String) = "spell-action:" + segment(id)
    private fun path(id: String) = "/char/" + segment(id) + "/"

    suspend fun pending(id: String) = local.read(key(id)) != null
    suspend fun concentration(id: String) = http.json(path(id)+"concentration")["concentration"].objectValue()

    suspend fun cast(id: String,derived: DndDerivedValues,details: JsonObject,session: CharacterSession?): CastReceipt {
        val intent = spellCastIntent(derived.sheet,details,derived.items,session?.uuid,derived.metadata)
        if (intent["dmCount"].number() > 0 || intent["targets"].arrayValue().any { it != JsonPrimitive("self") })
            require(session != null) { "Для выбора других целей нужна сессия." }
        return start(id,derived.sheet,CastingAction.Cast,intent)
    }

    suspend fun concentrate(id: String,sheet: CharacterSheet,spellId: Long? = null,end: String? = null): CastReceipt {
        require((spellId == null) != (end == null))
        val data = buildJsonObject {
            if (end != null) put("endId",segment(end)) else put("spellId",requireNotNull(spellId).also { require(it > 0) })
        }
        return start(id,sheet,CastingAction.Concentrate,data)
    }

    private suspend fun start(id: String,previous: CharacterSheet,action: CastingAction,fields: JsonObject) = gate.withLock {
        if (pending(id)) throw Problem(409,"Сначала получите результат предыдущего применения.")
        val saved = sheets.flush(id)
        require(saved.sheet.templateName == "DND5")
        if (saved.pending || previous.data != saved.sheet.data || local.read("d20-roll:$id") != null)
            throw Problem(409,"Лист изменился. Дождитесь подтверждения правок и проверьте параметры.")
        val command = CastingRequest(action,JsonObject(fields + mapOf(
            "version" to JsonPrimitive(saved.sheet.version), "clientActionId" to JsonPrimitive(Uuid.random().toString()),
        )))
        val raw = WireJson.encodeToString(command)
        queue.mark(id,true)
        local.commit(key(id),null,raw)
        deliver(id,command,raw)
    }

    suspend fun retry(id: String): CastReceipt = gate.withLock {
        val raw = local.read(key(id)) ?: throw Problem(409,"Применение уже обработано.")
        deliver(id,WireJson.decodeFromString<CastingRequest>(raw),raw)
    }

    private suspend fun deliver(id: String,command: CastingRequest,raw: String): CastReceipt {
        suspend fun clear() {
            local.commit(key(id),raw,null)
            queue.mark(id,false)
        }
        val response = try {
            http.json(path(id) + command.action.endpoint,"POST",command.body)
        } catch (e: Problem) {
            if (e.status in setOf(400,403,404,409,422)) clear()
            if (e.status == 409) sheets.open(id)
            throw e
        }
        require(when (command.action) {
            CastingAction.Cast -> "transfers" in response
            CastingAction.Concentrate -> "concentration" in response
        })
        val updated = sheets.open(id)
        if (updated.pending || updated.sheet.version < command.body.text("version").toLong())
            throw Problem(409,"Лист ещё обновляется. Повторите получение результата.")
        clear()
        return CastReceipt(response,updated)
    }
}
