package ru.dndshare.data

import kotlinx.coroutines.sync.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*
import kotlin.uuid.Uuid

@Serializable
data class EncounterSnapshot(val data: JsonObject, val version: Long) {
    val board get() = EncounterBoard(data)
}

val SheetPacket.waitingForSave: Boolean
    get() = metadata.singleOrNull()?.text("type") == "npc_effect_save"

val SheetPacket.waitingForRevival: Boolean
    get() = metadata.singleOrNull()?.text("type") == "player_revival"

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
                      rolls: List<JsonObject> = emptyList()) = lock.withLock {
        val patches = next.patches(previous.data)
        if (patches.isEmpty() && rolls.isEmpty()) return@withLock previous
        require(rolls.size <= next.rows.size && rolls.all {
            it.text("type") == "dice_roll" && it["data"].objectValue().text("kind") in setOf("initiative","saving_throw","dice") &&
                "sheetInitiative" !in it["data"].objectValue() && it.text("clientActionId").isNotBlank()
        })
        require(next.rows.size <= 2000 && view.master)
        val packet = SheetPacket(previous.version, Uuid.random().toString(), patches, rolls)
        enqueue(view,packet)
        send(view, packet)
    }

    suspend fun revive(view: SessionView, previous: EncounterSnapshot, player: JsonObject, uid: String, hp: Int) = lock.withLock {
        require(view.master && hp in 0..1_000_000)
        val version = requireNotNull(player["version"].referenceId())
        val next = previous.board.returnPlayer(uid, player)
        val id = Uuid.random().toString()
        val body = buildJsonObject {
            put("clientActionId", id)
            put("charUuid", player.text("charUuid"))
            put("uid", uid)
            put("baseVersion", previous.version)
            put("characterVersion", version)
            put("turnIndex", next.turn)
            put("hp", hp)
        }
        val packet = SheetPacket(previous.version, id, emptyList(), listOf(buildJsonObject {
            put("type", "player_revival")
            put("body", body)
        }))
        enqueue(view,packet)
        send(view,packet)
    }

    suspend fun effectSave(view: SessionView, previous: EncounterSnapshot, save: NpcEffectSave,
                           resolved: (EncounterRoll) -> Unit): EncounterSnapshot = lock.withLock {
        require(view.master && previous.board.rows.single { it.text("uid") == save.actor.uid } == save.row)
        val pending = buildJsonObject {
            put("type","npc_effect_save")
            put("save",WireJson.encodeToJsonElement(save))
        }
        val packet = SheetPacket(previous.version,Uuid.random().toString(),emptyList(),listOf(pending))
        enqueue(view,packet)
        send(view,packet,resolved)
    }

    private suspend fun enqueue(view: SessionView, packet: SheetPacket) {
        queue.commit(view.session.uuid, LocalChange(key(view), null, WireJson.encodeToString(packet)), true,
            mapOf("challenge:" + segment(view.session.uuid) to null, "impact:" + view.session.uuid to null))
    }

    suspend fun retry(view: SessionView) = lock.withLock {
        val saved = pending(view)
        if (saved == null) load(view) else send(view, saved)
    }

    private suspend fun send(view: SessionView, packet: SheetPacket,
                             resolved: (EncounterRoll) -> Unit = {}): EncounterSnapshot {
        var current = packet
        fun raw() = WireJson.encodeToString(current)
        suspend fun checkpoint(next: SheetPacket) {
            local.commit(key(view),raw(),WireJson.encodeToString(next))
            current = next
        }
        suspend fun remove() = queue.commit(view.session.uuid, LocalChange(key(view), raw(), null), false)
        try {
            if (current.waitingForRevival) {
                val body = current.metadata.single().getValue("body").jsonObject
                val reply = http.json(path(view) + "/revive", "POST", body)
                val version = reply["version"].referenceId()
                val expected = body["characterVersion"].referenceId()!! + if (body["hp"].number()>0) 1 else 0
                if (reply["clientActionId"] != body["clientActionId"] || version != current.baseVersion + 1 ||
                    reply["characterVersion"].referenceId() != expected) throw Problem(502,"Сервер не подтвердил возвращение игрока.")
                val actual = load(view)
                if (actual.version < version) throw Problem(502,"Ждём обновления боя.")
                remove()
                return actual
            }
            if (current.waitingForSave) {
                val save = WireJson.decodeFromJsonElement<NpcEffectSave>(current.metadata.single().getValue("save"))
                val scene = load(view)
                if (scene.version != current.baseVersion ||
                    scene.board.rows.singleOrNull { it.text("uid") == save.actor.uid } != save.row)
                    throw Problem(409,"Эффект изменился. Откройте его заново.")
                val dice = http.tableD20(view,current.mutationId,"saving_throw",save.plan.mode,null,save.actor.uid)
                val result = resolvePreparedD20(save.plan,dice.dice).copy(karmicDice = dice.karma)
                val roll = EncounterRoll(save.actor,result,save.plan.request)
                val next = save.apply(scene.board,result.total)
                checkpoint(current.copy(patches = next.patches(scene.data),metadata = listOf(roll.event(current.mutationId))))
                resolved(roll)
            }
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
                    (event["id"].referenceId() ?: 0L) < 1L) throw Problem(502, "Хроника не подтвердила бросок.")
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
