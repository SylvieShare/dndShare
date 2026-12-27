package ru.dndshare.data

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*

internal data class TableDice(val dice: List<Int>, val karma: JsonObject?)

internal suspend fun Transport.tableD20(view: SessionView, requestId: String, kind: String, mode: String,
    character: String?, npc: String?, previous: Int? = null): TableDice {
    require(view.master && (character == null) != (npc == null))
    val response = json("/sessions/" + segment(view.session.uuid) + "/d20", "POST", buildJsonObject {
        put("requestId", requestId); put("kind", kind); put("mode", mode)
        character?.let { put("charUuid", it) }
        npc?.let { put("npcUid", it) }
        previous?.let { put("previous", it) }
    })
    val dice = response["rolls"].arrayValue().map { it.number() }
    val count = if (previous != null || mode == "normal") 1 else 2
    if (dice.size != count || dice.any { it !in 1..20 }) throw Problem(502, "Сервер не подтвердил бросок.")
    val karma = if (response["karmic"] == JsonPrimitive(true)) buildJsonObject {
        put("before", response["balanceBefore"] ?: JsonNull)
        put("after", response["balanceAfter"] ?: JsonNull)
    } else null
    return TableDice(dice, karma)
}

@Serializable
data class ChallengeEntry(val requestId: String, val roll: ChallengeRoll)

@Serializable
data class PendingChallenge(
    val id: String, val owner: Long, val version: Long, val ability: String, val savingThrow: Boolean,
    val entries: List<ChallengeEntry>, val previous: JsonObject? = null,
    val results: Map<String, JsonObject> = emptyMap(), val rejected: Set<String> = emptySet(),
) {
    val finished get() = results.size + rejected.size == entries.size
    fun document(): JsonObject = buildJsonObject {
        previous?.forEach { (key, value) -> put(key, value) }
        put("ability", ability); put("savingThrow", savingThrow)
        if (entries.first().roll.red != null) put("system", "cyberpunk-red")
        put("results", JsonObject(previous?.get("results").objectValue() + results))
    }
}

data class ChallengeReceipt(val snapshot: EncounterSnapshot, val rejected: Set<String>)

/** A roll, its event, and the final board patch each retain their identity across transport failures. */
class EncounterChallenges internal constructor(
    private val http: Transport, private val local: LocalStore, private val user: User?, private val encounters: Encounters,
) {
    private val queue = DocumentQueue(local, "table-requests")
    private val gate = Mutex()
    private fun key(view: SessionView) = "challenge:" + segment(view.session.uuid)
    suspend fun pending(view: SessionView): PendingChallenge? {
        require(view.master)
        return local.record(key(view))
    }

    suspend fun start(view: SessionView, snapshot: EncounterSnapshot, ability: String, save: Boolean,
                      rolls: List<ChallengeRoll>): ChallengeReceipt = gate.withLock {
        require(view.master && user != null && rolls.isNotEmpty())
        val board = snapshot.board.reconcile(view.participants)
        val rows = board.rows.associateBy { it.text("uid") }
        val red = view.session.systemName == "Cyberpunk"
        require(rolls.map { it.actor.uid }.distinct().size == rolls.size)
        val previous = if (rolls.any { it.prior != null }) {
            val old = requireNotNull(board.challenge)
            val one = rolls.single()
            require(old.text("ability") == ability && old["results"].objectValue()[one.actor.uid] == one.prior &&
                (old["savingThrow"] == JsonPrimitive(true)) == save && !red)
            old
        } else null
        for (roll in rolls) {
            val actor = roll.actor
            val row = requireNotNull(rows[actor.uid])
            require(row.text("position") != "dead" && (roll.red != null) == red && (!red || !save))
            if (row.text("type") == "player") require(row.text("charUuid") == actor.charUuid && actor.itemId == null)
            else require(row.text("type") == "npc" && actor.charUuid == null && actor.itemId == row["itemId"].referenceId())
        }
        val command = PendingChallenge(Uuid.random().toString(), user.id, snapshot.version, ability, save,
            rolls.map { ChallengeEntry(Uuid.random().toString(), it) }, previous)
        val k = key(view)
        queue.commit(k, LocalChange(k, null, WireJson.encodeToString(command)), true,
            mapOf("encounter:" + view.session.uuid to null, "impact:" + view.session.uuid to null))
        send(view, command)
    }

    suspend fun retry(view: SessionView, expected: PendingChallenge): ChallengeReceipt = gate.withLock {
        if (pending(view) != expected) throw Problem(409, "Испытание изменилось в другом окне.")
        send(view, expected)
    }

    private suspend fun publish(view: SessionView, entry: ChallengeEntry): JsonObject {
        val roll = entry.roll
        val actor = roll.actor
        val result = if (roll.plan != null) {
            val plan = requireNotNull(roll.plan)
            val response = http.tableD20(view, entry.requestId, plan.request.kind, plan.mode,
                actor.charUuid, actor.uid.takeIf { actor.charUuid == null }, roll.prior?.get("roll")?.number())
            roll.resolve(response.dice).copy(karmicDice = response.karma)
        } else requireNotNull(roll.red)
        val body = roll.event(result, entry.requestId)
        val event = http.json("/sessions/" + segment(view.session.uuid) + "/events", "POST", body)["event"].objectValue()
        if (event.text("clientActionId") != entry.requestId || event.text("type") != "dice_roll" ||
            (event["id"].referenceId() ?: 0L) < 1L) throw Problem(502, "Хроника не подтвердила бросок.")
        return roll.record(result)
    }

    private suspend fun send(view: SessionView, initial: PendingChallenge): ChallengeReceipt {
        require(view.master && user?.id == initial.owner)
        val k = key(view)
        var batch = initial
        var raw = WireJson.encodeToString(initial)
        try {
            // Validate current DM rights before replaying any session-scoped rolls.
            val remote = encounters.load(view)
            if (!batch.finished && remote.version != batch.version)
                throw Problem(409, "Состав боя изменился. Подтверждённые броски остались в хронике.")
            val results = batch.results.toMutableMap()
            val rejected = batch.rejected.toMutableSet()
            var failure: Problem? = null
            val remaining = batch.entries.filter { it.roll.actor.uid !in results && it.roll.actor.uid !in rejected }
            for (group in remaining.chunked(4)) {
                val replies = coroutineScope {
                    group.map { entry -> async {
                        try { publish(view, entry) to null } catch (problem: Problem) { null to problem }
                    } }.awaitAll()
                }
                for ((index, reply) in replies.withIndex()) {
                    val uid = group[index].roll.actor.uid
                    val (value, error) = reply
                    when {
                        value != null -> results[uid] = value
                        error?.status in setOf(400, 404, 422) -> rejected.add(uid)
                        else -> failure = error
                    }
                }
                if (failure != null) break
            }
            if (remaining.isNotEmpty()) {
                batch = batch.copy(results = results, rejected = rejected)
                val updated = WireJson.encodeToString(batch)
                local.commit(k, raw, updated)
                raw = updated
            }
            failure?.let { throw it }
            if (batch.results.isEmpty()) throw Problem(400, "Нет подтверждённых бросков.")
            val patch = SheetPatch(path = sheetPath("challenge"), value = batch.document())
            val packet = SheetPacket(batch.version, batch.id, listOf(patch), emptyList())
            val receipt = http.submit("/sessions/" + segment(view.session.uuid) + "/encounter", packet)
            val saved = encounters.load(view)
            if (saved.version < receipt.version) throw Problem(502, "Ждём подтверждения испытания.")
            queue.clearCommand(k, raw)
            return ChallengeReceipt(saved, rejected)
        } catch (e: Problem) {
            if (e.status in setOf(400, 403, 404, 409, 413, 422) && local.read(k) == raw) queue.clearCommand(k, raw)
            throw e
        }
    }
}
