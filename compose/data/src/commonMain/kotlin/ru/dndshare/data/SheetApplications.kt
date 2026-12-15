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

data class ApplicationReceipt(val response: JsonObject,val sheet: SavedSheet)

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
    suspend fun concentration(id: String) = http.json(path(id)+"concentration")["concentration"].objectValue()

    suspend fun cast(id: String,derived: DndDerivedValues,details: JsonObject,session: CharacterSession?): ApplicationReceipt {
        val intent = spellCastIntent(derived.sheet,details,derived.items,session?.uuid,derived.metadata)
        if (intent["dmCount"].number() > 0 || intent["targets"].arrayValue().any { it != JsonPrimitive("self") })
            require(session != null) { "Для выбора других целей нужна сессия." }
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
            require(room.session.settings["interactions"].objectValue()["potions"]!=JsonPrimitive(false)) {
                "Применение предметов на других участников отключено мастером."
            }
            require(recipient=="dm" || room.participants.any { it.text("charUuid")==recipient }) {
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
        require(when (command.action) {
            ApplicationAction.Cast -> "transfers" in response
            ApplicationAction.Concentrate -> "concentration" in response
            ApplicationAction.Use -> response["result"] is JsonObject
            ApplicationAction.Offer -> {
                val transfer=response["transfer"].objectValue()
                transfer["id"].referenceId()?.let { it>0 }==true && transfer.text("purpose")=="use" &&
                    transfer.text("senderCharUuid")==id &&
                    (transfer.text("recipientCharUuid")==command.body.text("recipientCharUuid") ||
                        command.body.text("recipientCharUuid")=="dm" && transfer["addressedToDm"]==JsonPrimitive(true))
            }
        })
        val updated = sheets.open(id)
        val previous=command.body.text("version").toLong()
        val spent = command.action==ApplicationAction.Use || command.action==ApplicationAction.Offer
        if (updated.pending || updated.sheet.version<previous || spent && updated.sheet.version==previous)
            throw Problem(409,"Лист ещё обновляется. Повторите получение результата.")
        clear()
        return ApplicationReceipt(response,updated)
    }
}
