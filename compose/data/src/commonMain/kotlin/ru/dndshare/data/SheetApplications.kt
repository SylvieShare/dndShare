package ru.dndshare.data

import kotlinx.coroutines.sync.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

@Serializable
internal enum class ApplicationAction(val endpoint: String) {
    Cast("spell-cast"), Concentrate("concentration"), Use("usable-use"), Offer("item-transfers")
}

@Serializable
private data class ApplicationRequest(val action: ApplicationAction,val body: JsonObject)

data class ApplicationReceipt(val response: JsonObject, val sheet: SavedSheet, val sessionUuid: String?)

/** One command per D&D sheet across consumables, spells and concentration.
 * Original storage keys and enum values remain readable after an APK upgrade. */
class SheetApplications internal constructor(
    private val http: Transport,private val local: LocalStore,private val sheets: Characters,
) {
    private val gate = Mutex()
    private val queue = DocumentQueue(local,"spell-requests")
    private fun key(id: String) = "spell-action:" + segment(id)
    private fun path(id: String) = "/char/" + segment(id) + "/"

    suspend fun pending(id: String) = local.read(key(id)) != null
    /** The caster can query pending requests, but is not a reader of the recipient's journal. */
    suspend fun pendingTargets(id: String, requests:Set<Long>, concentration:String?): Set<Long> {
        val transfers = http.json(path(id)+"item-transfers")["transfers"] as? JsonArray
            ?: throw Problem(502, "Не удалось обновить запросы.")
        return transfers.map { raw ->
            val row = raw.objectValue()
            val key = row["id"].referenceId() ?: throw Problem(502, "Некорректный ответ о запросах.")
            val linked = row["application"].objectValue().text("concentrationId")
            key.takeIf {
                row.text("senderCharUuid")==id && row.text("purpose")=="use" && row.text("status")=="pending" &&
                    (key in requests || !concentration.isNullOrBlank() && linked==concentration)
            }
        }.filterNotNull().toSet()
    }

    suspend fun concentration(id: String) = http.json(path(id)+"concentration")["concentration"].objectValue()

    suspend fun cast(id: String,derived: DndDerivedValues,details: JsonObject,session: CharacterSession?, room: SessionView? = null): ApplicationReceipt {
        val intent = spellCastIntent(derived.sheet,details,derived.items,session?.uuid,derived.metadata)
        val peers = intent["targets"].arrayValue().map { it.jsonPrimitive.content }.filterNot { it == "self" }
        if (intent["dmCount"].number() > 0 || peers.isNotEmpty()) {
            require(session != null && !session.isGm && room != null && room.session.uuid == session.uuid &&
                !room.master && room.myCharUuid == id) { "Участие в сессии изменилось. Обновите список игроков." }
            require(room.allowsApplications("spells")) { "Мастер отключил применение заклинаний на других участниках." }
            val available = room.applicationRecipients(id).keys
            require(peers.all { it in available }) { "Получатель больше не участвует в этой сессии." }
        }
        return start(id,derived.sheet,ApplicationAction.Cast,intent)
    }

    suspend fun concentrate(id: String,sheet: CharacterSheet,spellId: Long? = null,end: String? = null): ApplicationReceipt {
        require((spellId == null) != (end == null))
        val data = buildJsonObject {
            if (end != null) put("endId",segment(end)) else put("spellId",requireNotNull(spellId).also { require(it > 0) })
        }
        return start(id,sheet,ApplicationAction.Concentrate,data)
    }

    suspend fun item(
        id:String,sheet:CharacterSheet,plan:ItemUse,option:String,room:SessionView?=null,recipient:String?=null,
    ):ApplicationReceipt {
        val hero=segment(id)
        val fields=plan.fields(option)
        if (recipient!=null) {
            require(room!=null && !room.master && room.myCharUuid==hero && recipient!=hero)
            require(room.allowsApplications("potions")) {
                "Применение предметов на других участников отключено мастером."
            }
            require(recipient=="dm" || recipient in room.applicationRecipients(hero)) {
                "Выберите участника этой сессии."
            }
            segment(recipient)
            segment(room.session.uuid)
        } else require(room==null)
        val fresh=http.json("/items/by-ids?ids="+plan.itemId)["items"].arrayValue()
            .map { WireJson.decodeFromJsonElement<CatalogueItem>(it) }.singleOrNull { it.id==plan.itemId }
            ?: throw Problem(404,"Предмет не найден в справочнике.")
        if (sheet.usableItem(plan.source,plan.uid,fresh)!=plan)
            throw Problem(409,"Варианты применения изменились. Заново откройте предмет.")
        if (recipient==null) return start(hero,sheet,ApplicationAction.Use,fields)
        return start(hero,sheet,ApplicationAction.Offer,buildJsonObject {
            fields.forEach { (key,value)-> put(key,value) }
            put("purpose","use")
            put("sessionUuid",requireNotNull(room).session.uuid)
            put("recipientCharUuid",recipient)
        })
    }

    private suspend fun start(id: String,previous: CharacterSheet,action: ApplicationAction,fields: JsonObject) = gate.withLock {
        if (pending(id)) throw Problem(409,"Сначала получите результат предыдущего применения.")
        val saved = sheets.flush(id)
        require(saved.sheet.templateName == "DND5")
        if (saved.pending || previous.data != saved.sheet.data || local.read("d20-roll:$id") != null)
            throw Problem(409,"Лист изменился. Дождитесь подтверждения правок и проверьте параметры.")
        val command = ApplicationRequest(action,JsonObject(fields + mapOf(
            "version" to JsonPrimitive(saved.sheet.version), "clientActionId" to JsonPrimitive(Uuid.random().toString()),
        )))
        val raw = WireJson.encodeToString(command)
        queue.commit(id,LocalChange(key(id),null,raw),true,sheetConditions(id,saved,key(id)))
        deliver(id,command,raw)
    }

    suspend fun retry(id: String): ApplicationReceipt = gate.withLock {
        val raw = local.read(key(id)) ?: throw Problem(409,"Применение уже обработано.")
        deliver(id,WireJson.decodeFromString<ApplicationRequest>(raw),raw)
    }

    private suspend fun deliver(id: String,command: ApplicationRequest,raw: String): ApplicationReceipt {
        suspend fun clear() {
            queue.commit(id, LocalChange(key(id),raw,null), false)
        }
        val response = try {
            http.json(path(id) + command.action.endpoint,"POST",command.body)
        } catch (e: Problem) {
            if (e.status in setOf(400,403,404,409,422)) clear()
            if (e.status == 409) sheets.open(id)
            throw e
        }
        val confirmed = when (command.action) {
            ApplicationAction.Cast -> castReceiptMatches(id, command.body, response)
            ApplicationAction.Concentrate -> "concentration" in response
            ApplicationAction.Use -> response["result"] is JsonObject
            ApplicationAction.Offer -> {
                val transfer=response["transfer"].objectValue()
                transfer["id"].referenceId()?.let { it>0 }==true && transfer.text("purpose")=="use" &&
                    transfer.text("senderCharUuid")==id &&
                    (transfer.text("recipientCharUuid")==command.body.text("recipientCharUuid") ||
                        command.body.text("recipientCharUuid")=="dm" && transfer["addressedToDm"]==JsonPrimitive(true))
            }
        }
        if (!confirmed) throw Problem(502, "Сервер не подтвердил все цели. Повторите получение результата.")
        val updated = sheets.open(id)
        val previous=command.body.text("version").toLong()
        val spent = command.action==ApplicationAction.Use || command.action==ApplicationAction.Offer ||
            command.action==ApplicationAction.Cast && (command.body["spendSlot"] == JsonPrimitive(true) ||
                JsonPrimitive("self") in command.body["targets"].arrayValue())
        if (updated.pending || updated.sheet.version<previous || spent && updated.sheet.version==previous)
            throw Problem(409,"Лист ещё обновляется. Повторите получение результата.")
        clear()
        return ApplicationReceipt(response, updated, command.body.text("sessionUuid").takeIf { it.isNotBlank() })
    }
}

fun SessionView.allowsApplications(kind: String): Boolean =
    session.settings["interactions"].objectValue()[kind] != JsonPrimitive(false)

fun SessionView.applicationRecipients(actor: String): Map<String, JsonObject> =
    participants.filter { it.text("charUuid").isNotBlank() && it.text("charUuid") !in setOf(actor, "dm", "self") }
        .associateBy { it.text("charUuid") }

/** A transport success alone must not clear an unconfirmed cast from the outbox. */
internal fun castReceiptMatches(actor: String, request: JsonObject, result: JsonObject): Boolean {
    val targets = request["targets"].arrayValue().map { it.jsonPrimitive.content }
    if (("self" in targets) != (result["self"] is JsonObject)) return false
    val offers = result["transfers"] as? JsonArray ?: return false
    val peers = targets.filterNot { it == "self" }.sorted()
    val dm = request["dmCount"].number()
    if (offers.size != peers.size + dm) return false
    val ids = mutableSetOf<Long>()
    val delivered = mutableListOf<String>()
    for (raw in offers) {
        val row = raw.objectValue()
        val key = row["id"].referenceId() ?: return false
        if (key <= 0 || !ids.add(key) || row.text("purpose") != "use" || row.text("senderCharUuid") != actor) return false
        if (row["addressedToDm"] != JsonPrimitive(true)) delivered.add(row.text("recipientCharUuid"))
    }
    return delivered.sorted() == peers
}
