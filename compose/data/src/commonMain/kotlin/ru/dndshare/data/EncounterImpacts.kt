package ru.dndshare.data

import kotlinx.coroutines.sync.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

internal suspend fun Transport.combatTargets(view: SessionView): List<JsonObject> {
    require(view.master)
    return json("/sessions/" + segment(view.session.uuid) + "/save-targets")["targets"]
        .arrayValue().filterIsInstance<JsonObject>().filter { sequenceTargetKey(it) != null }.distinctBy(::sequenceTargetKey)
}

@Serializable
data class PendingImpact(val id: String, val owner: Long, val body: JsonObject, val committed: Boolean = false)

/** A replay confirms a historical event. The live roster may already include later edits. */
data class ImpactReceipt(val snapshot: EncounterSnapshot, val results: List<JsonObject>, val replayed:Boolean)

/** One atomic command for a fixed set of targets. Never retry by rebuilding selection from the current roster. */
class EncounterImpacts internal constructor(
    private val http: Transport, private val local: LocalStore, private val user: User?, private val encounters: Encounters,
) {
    private val gate = Mutex()
    private val queue = DocumentQueue(local, "table-requests")
    private fun key(view: SessionView) = "impact:" + segment(view.session.uuid)

    suspend fun pending(view: SessionView): PendingImpact? {
        require(view.master)
        return local.record(key(view))
    }

    suspend fun targets(view: SessionView, rows: List<JsonObject>): List<JsonObject> {
        require(view.master && user != null && rows.size in 1..2000)
        require(rows.all { it.text("position") != "dead" } && rows.map { it.text("uid") }.distinct().size == rows.size)
        val current = http.combatTargets(view)
        return rows.map { row ->
            current.singleOrNull { target ->
                when (row.text("type")) {
                    "npc" -> target.text("kind") == "npc" && target.text("npcUid") == row.text("uid")
                    "player" -> target.text("kind") == "character" && target.text("charUuid") == row.text("charUuid")
                    else -> false
                }
            } ?: throw Problem(409, "Цель больше недоступна. Обновите состав группы.")
        }
    }

    suspend fun damage(view: SessionView, targets: List<JsonObject>, amount: Int, red: JsonObject? = null): ImpactReceipt =
        gate.withLock {
            require(view.master && user != null && amount in 1..100000 && targets.size in 1..50)
            val identities = targets.map { requireNotNull(applicationTarget(it)) }
            require(identities.distinct().size == identities.size)
            require(red == null || view.session.systemName == "Cyberpunk")
            val id = Uuid.random().toString()
            val command = PendingImpact(id, user.id, buildJsonObject {
                put("clientActionId", id)
                put("amount", amount)
                if (red != null) put("red", red)
                put("targets", JsonArray(identities.map { target -> buildJsonObject { put("target", target) } }))
            })
            val k = key(view)
            queue.commit(k, LocalChange(k, null, WireJson.encodeToString(command)), true,
                listOf("encounter:", "challenge:", "chronicle:").associate { it + view.session.uuid to null })
            send(view, command, replayed=false)
        }

    suspend fun retry(view: SessionView, command: PendingImpact): ImpactReceipt = gate.withLock {
        if (pending(view) != command) throw Problem(409, "Операция уже обработана в другом окне.")
        send(view, command, replayed=true)
    }

    private suspend fun send(view: SessionView, command: PendingImpact, replayed:Boolean): ImpactReceipt {
        require(view.master && user?.id == command.owner && command.id == command.body.text("clientActionId"))
        val k = key(view)
        var raw = WireJson.encodeToString(command)
        var results = emptyList<JsonObject>()
        if (!command.committed) {
            val reply = try {
                http.json("/sessions/" + segment(view.session.uuid) + "/impacts", "POST", command.body)
            } catch (e: Problem) {
                if (e.status in setOf(400,403,404,409,413,422)) queue.clearCommand(k, raw)
                throw e
            }
            val event = reply["event"].objectValue()
            results = event["data"].objectValue()["impacts"].arrayValue().filterIsInstance<JsonObject>()
            val expected = command.body["targets"].arrayValue().map { sequenceTargetKey(it.jsonObject["target"].objectValue()) }
            if (event.text("clientActionId") != command.id || event.text("type") != "damage_applied" ||
                (event["id"].referenceId() ?: 0) <= 0 || results.size != expected.size ||
                results.map { it.text("key") }.toSet() != expected.toSet() || results.any {
                    sequenceTargetKey(it["target"].objectValue()) != it.text("key") ||
                        it["before"] !is JsonObject || it["after"] !is JsonObject
                }) throw Problem(502, "Не удалось подтвердить урон по всем целям. Проверьте отправку повторно.")
            val confirmed = WireJson.encodeToString(command.copy(committed = true))
            local.commit(k, raw, confirmed)
            raw = confirmed
        }
        val fresh = try { encounters.load(view) } catch (e: Problem) {
            if (e.status in setOf(403,404)) queue.clearCommand(k, raw)
            throw e
        }
        queue.clearCommand(k, raw)
        return ImpactReceipt(fresh, results, replayed)
    }
}
