package ru.dndshare.data

import kotlinx.coroutines.sync.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

@Serializable
data class ExperienceGrant(val actor: String, val packet: SheetPacket)

@Serializable
data class ExperienceBatch(val id: String, val owner: Long, val amount: Int, val total: Int, val remaining: List<ExperienceGrant>)

fun JsonObject.experiencePoints(red: Boolean): Int? {
    val values = get("data").objectValue()["values"] as? JsonObject ?: return null
    val level = values[if (red) "progression" else "lvl"] as? JsonObject ?: return null
    val value = level[if (red) "ipAvailable" else "exp"] ?: return 0
    return (value as? JsonPrimitive)?.intOrNull?.takeIf { it >= 0 }
}

fun experienceLimit(red: Boolean) = if (red) 100_000_000 else Int.MAX_VALUE

/** No participant snapshots in storage. Confirmed grants are retired independently, even across a restart. */
class RosterExperience internal constructor(private val http: Transport, private val local: LocalStore, private val user: User?) {
    private val gate = Mutex()
    private val queue = DocumentQueue(local, "table-requests")
    private fun key(view: SessionView) = "experience:" + segment(view.session.uuid)
    suspend fun pending(view: SessionView): ExperienceBatch? {
        require(view.master)
        return local.record(key(view))
    }

    private suspend fun roster(view: SessionView): Map<String,JsonObject> {
        require(view.master && user != null)
        val current = http.get<SessionView>("/sessions/" + segment(view.session.uuid))
        if (!current.master || current.session.uuid != view.session.uuid || current.session.systemName != view.session.systemName)
            throw Problem(403, "Доступ мастера к сессии изменился.")
        return current.participants.filter { it["canOpenSheet"] == JsonPrimitive(true) }.associateBy { it.text("charUuid") }
    }

    suspend fun award(view: SessionView, actors: Set<String>, amount: Int): ExperienceBatch = gate.withLock {
        require(view.master && user != null && actors.isNotEmpty() && amount > 0)
        val red = view.session.systemName == "Cyberpunk"
        val current = roster(view)
        val grants = actors.map { id ->
            val member = current[id] ?: throw Problem(409, "В составе группы произошли изменения.")
            val value = member.experiencePoints(red) ?: throw Problem(409, "Участнику недоступно начисление.")
            if (value.toLong() + amount > experienceLimit(red)) throw Problem(400, "Слишком большое начисление.")
            val path = if (red) sheetPath("values","progression","ipAvailable") else sheetPath("values","lvl","exp")
            val patch = SheetPatch(path = path, value = JsonPrimitive(value + amount))
            val version = member["version"].referenceId() ?: throw Problem(409, "Обновите список игроков.")
            ExperienceGrant(segment(id), SheetPacket(version, Uuid.random().toString(), listOf(patch),
                listOf(buildJsonObject { put("action","experience") })))
        }
        val batch = ExperienceBatch(Uuid.random().toString(), user.id, amount, grants.size, grants)
        val k = key(view)
        queue.commit(k, LocalChange(k, null, WireJson.encodeToString(batch)), true,
            listOf("encounter:", "impact:", "challenge:").associate { it + view.session.uuid to null })
        send(view, batch, current.keys)
    }

    suspend fun retry(view: SessionView, expected: ExperienceBatch): ExperienceBatch = gate.withLock {
        if (pending(view) != expected || user?.id != expected.owner) throw Problem(409, "Начисление изменилось в другом окне.")
        send(view, expected, roster(view).keys)
    }

    suspend fun stop(view: SessionView, expected: ExperienceBatch) = gate.withLock {
        require(view.master && user?.id == expected.owner)
        queue.clearCommand(key(view), WireJson.encodeToString(expected))
    }

    private suspend fun send(view: SessionView, original: ExperienceBatch, allowed: Set<String>): ExperienceBatch {
        var current = original
        val k = key(view)
        for (grant in original.remaining) {
            if (grant.actor !in allowed) continue
            try {
                http.submit("/char/" + segment(grant.actor) + "/data", grant.packet)
            } catch (problem: Problem) {
                if (problem.status == 401) throw problem
                if (problem.status == 0) break
                continue
            }
            val next = current.copy(remaining = current.remaining - grant)
            val raw = WireJson.encodeToString(current)
            if (next.remaining.isEmpty()) queue.clearCommand(k, raw)
            else local.commit(k, raw, WireJson.encodeToString(next))
            current = next
        }
        return current
    }
}
