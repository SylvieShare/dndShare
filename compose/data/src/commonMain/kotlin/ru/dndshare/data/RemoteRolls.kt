package ru.dndshare.data

import kotlinx.coroutines.sync.*
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.dndshare.client.character.*
import kotlin.uuid.Uuid

/** The server rolls and spends resources. Reuse an unacknowledged request byte for byte. */
class RemoteRolls internal constructor(
    private val http: Transport, private val local: LocalStore, private val sheets: Characters,
    private val red: Boolean,
) {
    private val gate = Mutex()
    private val queue = DocumentQueue(local, if (red) "red-requests" else "d20-requests")
    private val endpoint = if (red) "/red-roll" else "/dice-roll"
    private fun key(id: String) = (if (red) "red-roll:" else "d20-roll:") + segment(id)
    suspend fun pending(id: String): JsonObject? = local.record(key(id))

    /** A personal RED prompt has no live room stream. Check for a transfer before
     * queuing any cost. A bound room is checked by the server inside the roll transaction.
     * Receipt retries always use perform(id, null) with the original packet. */
    suspend fun confirmRed(id:String, input:JsonObject, previous:CharacterSheet, room:String?):Pair<JsonObject,SavedSheet> {
        require(red && "sessionUuid" !in input)
        if (room==null && sheets.sessions(id).isNotEmpty())
            throw Problem(409,"Сессия изменилась. Откройте бросок заново.")
        val packet=if (room==null) input else JsonObject(input+("sessionUuid" to JsonPrimitive(room)))
        return perform(id,packet,previous)
    }

    suspend fun perform(id: String, input: JsonObject?, previous: CharacterSheet? = null): Pair<JsonObject,SavedSheet> {
        require(red)
        return send(id,input,previous)
    }

    suspend fun d20(
        id: String, previous: CharacterSheet? = null, session: CharacterSession? = null, plan: PreparedD20Roll? = null,
        status: StatusSaveOutcomes? = null, cost: SheetEdit? = null, weaponStart: WeaponUsePlan? = null,
    ): Pair<SheetRollResult,SavedSheet> {
        require(!red)
        require(cost == null || (plan != null && previous != null && status == null))
        val input = if (plan != null) buildJsonObject {
            requireNotNull(previous)
            require((plan.request.statusAction==null)==(status==null))
            if (status!=null) {
                require(plan.request.kind=="saving_throw" && status.dc in 1..100 && previous.values["states"]==status.before)
                put("statusSave",WireJson.encodeToJsonElement(status))
            }
            put("sessionUuid",segment(requireNotNull(session).uuid))
            put("prepared",WireJson.encodeToJsonElement(plan))
            val useId = plan.request.eventData.text("weaponUseId")
            if (useId.isNotBlank()) {
                val uid = plan.request.targetUid
                require(uid.isNotBlank() && plan.request.kind == "attack")
                put("weaponUse", buildJsonObject {
                    put("uid", uid)
                    if (weaponStart == null) put("id", useId)
                    else {
                        require(weaponStart.event.text("id") == useId)
                        put("start", weaponStart.event)
                        val before = weaponUseState(previous, uid)
                        if (before.isNotEmpty()) put("previous", before)
                    }
                })
            }
            if (cost != null) {
                require(cost.metadata.isEmpty() && cost.patches.size in 1..100)
                require(createSheetEdit(previous.data,cost.patches).before == cost.before) {
                    "Перед броском изменились ресурсы или состояния. Проверьте лист."
                }
            }
            put("patches",cost?.patches.orEmpty().wireOperations())
            put("before",WireJson.encodeToJsonElement(cost?.before.orEmpty()))
        } else null
        val (roll,updated) = send(id,input,previous)
        return WireJson.decodeFromJsonElement<SheetRollResult>(roll) to updated
    }

    private suspend fun send(id: String,input: JsonObject?,previous: CharacterSheet?): Pair<JsonObject,SavedSheet> = gate.withLock {
        val key = key(id)
        val old = local.read(key)
        val request = if (old != null) {
            if (input != null) throw Problem(409, "Сначала получите результат предыдущего броска.")
            WireJson.parseToJsonElement(old).jsonObject
        } else {
            if (input == null) throw Problem(409, "Бросок уже обработан.")
            if (local.read("spell-action:$id") != null)
                throw Problem(409,"Сначала получите результат применения предмета или заклинания.")
            val current = sheets.flush(id)
            if (current.pending) throw Problem(409, "Сначала разрешите конфликт сохранения.")
            require(current.sheet.templateName == if (red) "CYBERPUNK_RED" else "DND5")
            if (previous != null && previous.data != current.sheet.data)
                throw Problem(409,"Перед броском изменились параметры листа. Проверьте их ещё раз.")
            val command = JsonObject(input + mapOf(
                "version" to JsonPrimitive(current.sheet.version),
                (if (red) "actionId" else "clientActionId") to JsonPrimitive(Uuid.random().toString()),
            ))
            queue.commit(id,LocalChange(key,null,command.toString()),true,sheetConditions(id,current,key))
            command
        }
        suspend fun clear() {
            queue.commit(id, LocalChange(key, old ?: request.toString(), null), false)
        }
        val receipt = try {
            http.json("/char/" + segment(id) + endpoint, "POST", request)
        } catch (error: Problem) {
            if (error.status in setOf(400,403,404,409,422)) clear()
            if (error.status == 409) sheets.open(id)
            throw error
        }
        val rolled = receipt.getValue("roll").jsonObject
        if (!red) WireJson.decodeFromJsonElement<SheetRollResult>(rolled)
        val fresh = sheets.open(id)
        if (fresh.pending || fresh.sheet.version < receipt.text("version").toLong()) {
            throw Problem(409, "Лист обновляется. Повторите получение результата.")
        }
        clear()
        rolled to fresh
    }
}
