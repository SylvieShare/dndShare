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

    suspend fun apply(view: SessionView, previous: EncounterSnapshot, next: EncounterBoard,
                      initiative: List<JsonObject> = emptyList()) = lock.withLock {
        val patches = next.patches(previous.data)
        if (patches.isEmpty() && initiative.isEmpty()) return@withLock previous
        require(initiative.size <= next.rows.size && initiative.all {
            it.text("type") == "dice_roll" && it["data"].objectValue().text("kind") == "initiative" &&
                "sheetInitiative" !in it["data"].objectValue() && it.text("clientActionId").isNotBlank()
        })
        require(next.rows.size <= 2000 && view.master)
        val packet = SheetPacket(previous.version, Uuid.random().toString(), patches, initiative)
        queue.commit(view.session.uuid, LocalChange(key(view), null, WireJson.encodeToString(packet)), true,
            mapOf("challenge:" + segment(view.session.uuid) to null, "impact:" + view.session.uuid to null))
        send(view, packet)
    }

    suspend fun retry(view: SessionView) = lock.withLock {
        val saved = pending(view)
        if (saved == null) load(view) else send(view, saved)
    }

    private suspend fun send(view: SessionView, packet: SheetPacket): EncounterSnapshot {
        var current = packet
        fun raw() = WireJson.encodeToString(current)
        suspend fun checkpoint(next: SheetPacket) {
            local.commit(key(view),raw(),WireJson.encodeToString(next))
            current = next
        }
        suspend fun remove() = queue.commit(view.session.uuid, LocalChange(key(view), raw(), null), false)
        try {
            // Metadata is local to the outbox. Only a confirmed scene can produce timeline entries.
            if (current.patches.isNotEmpty()) {
                val receipt = http.submit(path(view), current.copy(metadata = emptyList()))
                if (current.metadata.isNotEmpty()) checkpoint(current.copy(baseVersion = receipt.version, patches = emptyList()))
                else {
                    val actual = load(view)
                    if (actual.version < receipt.version) throw Problem(502, "Ждём подтверждения версии боя.")
                    remove()
                    return actual
                }
            }
            // Revalidate the master role on every resume, including when a reroll kept the same total.
            val actual = load(view)
            if (actual.version < current.baseVersion) throw Problem(502, "Ждём подтверждения версии боя.")
            while (current.metadata.isNotEmpty()) {
                val body = current.metadata.first()
                val event = http.json("/sessions/" + segment(view.session.uuid) + "/events", "POST", body)["event"].objectValue()
                if (event.text("clientActionId") != body.text("clientActionId") || event.text("type") != "dice_roll" ||
                    (event["id"].referenceId() ?: 0L) < 1L) throw Problem(502, "Хроника не подтвердила инициативу.")
                if (current.metadata.size == 1) break
                checkpoint(current.copy(metadata = current.metadata.drop(1)))
            }
            remove()
            return actual
        } catch (problem: Problem) {
            if (problem.status in setOf(400,403,404,409,413,422) && local.read(key(view)) == raw()) remove()
            if (problem.status == 409) throw Problem(409, "Бой уже изменился. Проверьте обновлённую сцену перед повтором действия.")
            throw problem
        }
    }
}
