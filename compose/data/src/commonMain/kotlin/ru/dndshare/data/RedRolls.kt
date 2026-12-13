package ru.dndshare.data

import kotlinx.coroutines.sync.*
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import kotlin.uuid.Uuid

/** The server rolls and spends resources. Reuse an unacknowledged request byte for byte. */
class RedRolls internal constructor(
    private val http: Transport, private val local: LocalStore, private val sheets: Characters,
) {
    private val gate = Mutex()
    private val queue = DocumentQueue(local, "red-requests")
    private fun key(id: String) = "red-roll:" + segment(id)
    suspend fun pending(id: String): JsonObject? = local.record(key(id))

    suspend fun perform(id: String, input: JsonObject?): Pair<JsonObject,SavedSheet> = gate.withLock {
        val key = key(id)
        val old = local.read(key)
        val request = if (old != null) {
            if (input != null) throw Problem(409, "Сначала получите результат предыдущего броска.")
            WireJson.parseToJsonElement(old).jsonObject
        } else {
            if (input == null) throw Problem(409, "Бросок уже обработан.")
            val current = sheets.flush(id)
            if (current.pending) throw Problem(409, "Сначала разрешите конфликт сохранения.")
            require(current.sheet.templateName == "CYBERPUNK_RED")
            val command = JsonObject(input + mapOf(
                "version" to JsonPrimitive(current.sheet.version),
                "actionId" to JsonPrimitive(Uuid.random().toString()),
            ))
            queue.mark(id, true)
            local.commit(key, null, command.toString())
            command
        }
        suspend fun clear() {
            local.commit(key, old ?: request.toString(), null)
            queue.mark(id, false)
        }
        val receipt = try {
            http.json("/char/" + segment(id) + "/red-roll", "POST", request)
        } catch (error: Problem) {
            if (error.status in setOf(400,403,404,409,422)) clear()
            if (error.status == 409) sheets.open(id)
            throw error
        }
        val rolled = receipt.getValue("roll").jsonObject
        val fresh = sheets.open(id)
        if (fresh.pending || fresh.sheet.version < receipt.text("version").toLong()) {
            throw Problem(409, "Лист обновляется. Повторите получение результата.")
        }
        clear()
        rolled to fresh
    }
}
