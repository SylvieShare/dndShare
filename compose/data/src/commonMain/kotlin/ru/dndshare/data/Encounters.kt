package ru.dndshare.data

import kotlinx.coroutines.sync.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.EncounterBoard
import kotlin.uuid.Uuid

@Serializable
data class EncounterSnapshot(val data: JsonObject, val version: Long) {
    val board get() = EncounterBoard(data)
}

/** The server is authoritative for the scene. The outbox retains only explicitly submitted mutations. */
class Encounters internal constructor(private val http: Transport, private val local: LocalStore) {
    private val lock = Mutex()
    private val queue = DocumentQueue(local, "combat-requests")
    private fun path(view: SessionView): String {
        require(view.master)
        return "/sessions/" + segment(view.session.uuid) + "/encounter"
    }
    private fun key(view: SessionView) = "encounter:" + segment(view.session.uuid)

    suspend fun load(view: SessionView): EncounterSnapshot = http.get(path(view))

    suspend fun pending(view: SessionView): SheetPacket? {
        require(view.master)
        return local.record(key(view))
    }

    suspend fun apply(view: SessionView, previous: EncounterSnapshot, next: EncounterBoard) = lock.withLock {
        val patches = next.patches(previous.data)
        if (patches.isEmpty()) return@withLock previous
        require(next.rows.size <= 2000 && view.master)
        val packet = SheetPacket(previous.version, Uuid.random().toString(), patches)
        queue.commit(view.session.uuid, LocalChange(key(view), null, WireJson.encodeToString(packet)), true,
            mapOf("challenge:" + segment(view.session.uuid) to null, "impact:" + view.session.uuid to null))
        send(view, packet)
    }

    suspend fun retry(view: SessionView) = lock.withLock {
        val saved = pending(view)
        if (saved == null) load(view) else send(view, saved)
    }

    private suspend fun send(view: SessionView, packet: SheetPacket): EncounterSnapshot {
        suspend fun remove() {
            queue.commit(view.session.uuid, LocalChange(key(view), WireJson.encodeToString(packet), null), false)
        }
        try {
            val receipt = http.submit(path(view), packet)
            val actual = load(view)
            if (actual.version < receipt.version) throw Problem(502, "Ждём подтверждения версии боя.")
            remove()
            return actual
        } catch (problem: Problem) {
            if (problem.status in setOf(400,403,404,409,422)) remove()
            if (problem.status == 409) throw Problem(409, "Бой уже изменился. Проверьте обновлённую сцену перед повтором действия.")
            throw problem
        }
    }
}
