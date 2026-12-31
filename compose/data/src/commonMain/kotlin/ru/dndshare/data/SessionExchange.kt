package ru.dndshare.data

import kotlinx.coroutines.sync.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.dndshare.client.character.*
import kotlin.uuid.Uuid

@Serializable
internal enum class ExchangeKind { Message, Item, Money, Stock, Offer, Decision }

@Serializable
@ConsistentCopyVisibility
data class PendingExchange internal constructor(
    internal val kind: ExchangeKind, internal val sender: String?, internal val entry: String?,
    internal val body: JsonObject, val description: String,
) {
    val isTransfer get() = kind in setOf(ExchangeKind.Item,ExchangeKind.Money,ExchangeKind.Decision)
    /** History comes from the current conversation, never from an optimistic local row. */
    fun deliveredIn(view:SessionView, history:ChatWindow):Boolean {
        val token=body.text("clientActionId")
        if (view.master || sender.isNullOrBlank() || sender!=view.myCharUuid || token.isBlank() ||
            body.text("sessionUuid")!=view.session.uuid || kind!=ExchangeKind.Message ||
            body.text("type")!="chat_message" || body.text("message").isBlank()) return false
        return history.rows.any { event ->
            val data=event["data"].objectValue()
            event.text("type")=="chat_message" && event.text("clientActionId")==token &&
                data.text("senderCharUuid")==sender && data["recipientCharUuid"]==body["recipientCharUuid"] &&
                data["message"]==body["message"]
        }
    }

    fun matchesMessage(peer:String,text:String) =
        kind==ExchangeKind.Message && body.text("type")=="chat_message" &&
            body.text("recipientCharUuid")==peer && body.text("message")==text.trim()
}

class SessionExchange internal constructor(
    private val http: Transport, private val local: LocalStore, private val sheets: Characters,
) {
    private val gate = Mutex()
    private val index = DocumentQueue(local,"table-requests")
    private fun session(view: SessionView) = "/sessions/" + segment(view.session.uuid)
    private fun sender(view: SessionView) = segment(requireNotNull(view.myCharUuid))
    private fun key(view: SessionView) = "exchange:" + segment(view.session.uuid) + ":" +
        if (view.master) "gm" else sender(view)
    suspend fun pending(view: SessionView): PendingExchange? = local.record(key(view))
    suspend fun pendingTransfer(room: String, hero: String): PendingExchange? =
        local.record<PendingExchange>("exchange:"+segment(room)+":"+segment(hero))?.takeIf { it.isTransfer && it.sender==hero }

    private suspend fun send(view: SessionView, saved: PendingExchange): JsonObject? {
        val path = when (saved.kind) {
            ExchangeKind.Decision -> {
                require(!view.master && sender(view)==saved.sender && (saved.entry?.toLongOrNull() ?: 0L)>0L)
                "/char/"+sender(view)+"/item-transfers/"+saved.entry+"/resolve"
            }
            ExchangeKind.Stock, ExchangeKind.Offer -> {
                require(view.master)
                val inventory = session(view) + "/inventory"
                if (saved.kind == ExchangeKind.Stock) inventory
                else inventory + "/" + segment(requireNotNull(saved.entry)) + "/transfer"
            }
            else -> {
                require(sender(view) == saved.sender && saved.body.text("sessionUuid") == view.session.uuid)
                "/char/" + sender(view) + when (saved.kind) {
                    ExchangeKind.Message -> "/interactions"
                    ExchangeKind.Item -> "/item-transfers"
                    ExchangeKind.Money -> "/money-transfers"
                }
            }
        }
        val raw = WireJson.encodeToString(saved)
        val receipt = try {
            val response = http.call(path, "POST", saved.body)
            if (saved.isTransfer) saved.transferReceipt(response) else null
        } catch (problem: Problem) {
            if (problem.status in setOf(400,403,404,409,413,422)) index.clearCommand(key(view),raw)
            throw problem
        }
        index.clearCommand(key(view),raw)
        return receipt
    }

    private suspend fun submit(
        view: SessionView, kind: ExchangeKind, description: String, entry: String? = null,
        build: JsonObjectBuilder.() -> Unit,
    ) = gate.withLock {
        val inventory = kind == ExchangeKind.Stock || kind == ExchangeKind.Offer
        val actor = if (inventory) null else sender(view)
        require(!inventory || view.master)
        val command = PendingExchange(kind, actor, entry, buildJsonObject {
            put("clientActionId", Uuid.random().toString())
            if (!inventory) put("sessionUuid", segment(view.session.uuid))
            build()
        }, description)
        if (pending(view) != null) throw Problem(409, "Сначала проверьте предыдущую отправку.")
        index.putCommand(key(view),WireJson.encodeToString(command))
        send(view, command)
        Unit
    }

    suspend fun confirmMessage(view:SessionView, expected:PendingExchange, history:ChatWindow):Boolean = gate.withLock {
        if (!expected.deliveredIn(view,history) || pending(view)!=expected) return@withLock false
        index.clearCommand(key(view),WireJson.encodeToString(expected))
        true
    }

    suspend fun retry(view: SessionView, expected: PendingExchange) = gate.withLock {
        if (pending(view) != expected) throw Problem(409, "Список отправок изменился.")
        send(view,expected)
    }

    suspend fun inbox(id:String,session:String) = http.partyInbox(id,session)

    suspend fun chat(view: SessionView, peer: String, before: Long? = null) =
        http.json("/char/" + sender(view) + "/interactions?sessionUuid=" + segment(view.session.uuid) +
            "&peer=" + segment(peer) + (before?.let { "&before=$it" } ?: ""))

    /** The inbox includes both sides of an active round, even when the invitation is older than chat page one. */
    suspend fun round(view:SessionView,peer:String,known:Long?):JsonObject {
        val me=sender(view)
        require(peer!=me)
        fun rounds(doc:JsonObject)=doc["events"].arrayValue().filterIsInstance<JsonObject>().filter { row ->
            val data=row["data"].objectValue()
            val from=data.text("senderCharUuid")
            val to=data.text("recipientCharUuid")
            row.text("type")=="rps_challenge" && ((from==me && to==peer) || (from==peer && to==me))
        }
        val pending=http.json("/char/$me/interactions?sessionUuid="+segment(view.session.uuid))
        rounds(pending).firstOrNull { it["data"].objectValue().text("status") in setOf("pending","choosing") }
            ?.let { return it }
        var before:Long?=null
        while (true) {
            val doc=chat(view,peer,before)
            rounds(doc).maxByOrNull { it["id"].referenceId() ?: 0L }?.let { return it }
            if (known==null || doc["hasMore"]!=JsonPrimitive(true)) break
            val oldest=doc["events"].arrayValue().mapNotNull { it.objectValue()["id"].referenceId() }.minOrNull() ?: break
            if (oldest<=known || oldest>=(before ?: Long.MAX_VALUE)) break
            before=oldest
        }
        return buildJsonObject {}
    }

    suspend fun read(view: SessionView, peer: String, through: Long) {
        require(through > 0)
        http.call("/char/" + sender(view) + "/interactions/read","POST",buildJsonObject {
            put("sessionUuid",segment(view.session.uuid)); put("peerUuid",segment(peer)); put("throughId",through)
        })
    }

    suspend fun message(view: SessionView, peer: String, message: String, challenge: Boolean = false) =
        submit(view, ExchangeKind.Message, if (challenge) "Игровой вызов" else "Сообщение") {
            require(peer != sender(view) && (challenge || message.trim().length in 1..2000))
            put("recipientCharUuid",segment(peer))
            put("type", if (challenge) "rps_challenge" else "chat_message")
            put("message", if (challenge) "" else message.trim())
        }

    suspend fun decide(view: SessionView, event: Long, decision: String) {
        require(event > 0 && decision in setOf("accept","decline","cancel","rock","paper","scissors"))
        http.call("/char/" + sender(view) + "/interactions/$event/resolve","POST",
            buildJsonObject { put("decision", decision) })
    }

    suspend fun transfers(view: SessionView) = http.json("/char/" + sender(view) + "/item-transfers")
    suspend fun resolve(view: SessionView, id: Long, accept: Boolean):JsonObject = gate.withLock {
        require(!view.master && id > 0)
        sheets.synced(sender(view))
        if (pending(view)!=null) throw Problem(409,"Сначала проверьте предыдущую отправку.")
        // The transfer ID and the decision form the server's idempotency key.
        val command = PendingExchange(ExchangeKind.Decision,sender(view),id.toString(),
            buildJsonObject { put("decision",if (accept) "accept" else "reject") },
            (if (accept) "Принятие" else "Отказ или отзыв") + " · №$id")
        index.putCommand(key(view),WireJson.encodeToString(command))
        requireNotNull(send(view,command))
    }

    suspend fun applicationTargets(view:SessionView):List<JsonObject> {
        require(view.master)
        return http.json(session(view)+"/application-targets")["targets"].arrayValue()
            .filterIsInstance<JsonObject>().filter { applicationTarget(it)!=null }
    }

    suspend fun resolveApplication(view:SessionView,event:Long,target:JsonObject?):JsonObject {
        require(view.master && event>0)
        val who=if (target==null) buildJsonObject {} else requireNotNull(applicationTarget(target))
        return masterTransferDecision(view,event,"application",buildJsonObject {
            put("decision",if (target==null) "reject" else "accept")
            put("target",who)
        })
    }

    private suspend fun verify(view: SessionView, version: Long): CharacterSheet {
        val hero = sender(view)
        sheets.synced(hero)
        val current = sheets.open(hero)
        if (current.pending || current.sheet.version != version) throw Problem(409,"Лист изменился. Обновите список предметов.")
        return current.sheet
    }

    suspend fun give(view: SessionView, to: String, version: Long, source: String, uid: String, label: String) {
        require(source in setOf("weapon","items") && uid.isNotBlank() && uid.encodeToByteArray().size<=200 && to != sender(view))
        if (!view.allowsApplications("items")) throw Problem(409,"Мастер отключил передачу предметов.")
        verify(view,version)
        submit(view,ExchangeKind.Item,"Передача · $label") {
            put("recipientCharUuid",segment(to)); put("source",source); put("entryUid",uid)
            put("purpose","transfer"); put("version",version)
        }
    }

    suspend fun coins(view: SessionView, to: String, version: Long, currency: Long, count: Long) {
        require(currency > 0 && count in 1..MAX_WALLET_AMOUNT && to != "dm" && to != sender(view))
        val current = verify(view,version)
        val amounts = current.values["money"].objectValue()["amounts"].objectValue()
        val balance = runCatching { walletAmount(amounts, currency.toString()) }.getOrNull()
        if (balance == null || count > balance) throw Problem(409,"Проверьте баланс в кошельке.")
        submit(view,ExchangeKind.Money,"Передача монет · $count") {
            put("recipientCharUuid",segment(to)); put("currencyId",currency); put("amount",count); put("version",version)
        }
    }

    suspend fun addStock(view:SessionView,draft:StockDraft) =
        submit(view,ExchangeKind.Stock,"Добавление · "+draft.name) {
            put("source",draft.source)
            put("name",draft.name)
            put("entry",draft.entry)
        }

    suspend fun offer(view: SessionView, entry: String, recipient: String, label: String) =
        submit(view,ExchangeKind.Offer,"Предложение · $label",entry) {
            put("recipientCharUuid",segment(recipient))
        }

    suspend fun moveStock(view:SessionView,id:String,from:Int,to:Int,target:String?) {
        require(view.master && from>=0 && to>=0 && id!=target)
        if (from==to) return
        http.call(session(view)+"/inventory/"+segment(id)+"/move","POST",buildJsonObject {
            put("fromSlot",from)
            put("slot",to)
            put("targetEntryId",target?.let { JsonPrimitive(segment(it)) } ?: JsonNull)
        })
    }

    suspend fun deleteStock(view: SessionView, entry: String) {
        require(view.master)
        http.call(session(view) + "/inventory/" + segment(entry),"DELETE")
    }

    suspend fun approve(view: SessionView, event: Long):JsonObject {
        require(view.master && event > 0)
        return masterTransferDecision(view,event,"approve")
    }

    // Both the stock panel and the chronicle need the final state, even when
    // the recipient made the opposite decision while the request was in flight.
    private suspend fun masterTransferDecision(
        view:SessionView,event:Long,operation:String,body:JsonObject?=null,
    ):JsonObject {
        val events=session(view)+"/events"
        val response=try {
            http.call("$events/$event/$operation","POST",body)
        } catch (failure:Problem) {
            if (failure.status!=409 && failure.status!=0 && failure.status !in 500..599) throw failure
            return transferUpdate(events,event) ?: throw failure
        }
        val receipt=runCatching { WireJson.parseToJsonElement(response).objectValue()["transfer"].objectValue() }.getOrNull()
        if (receipt!=null && receipt["eventId"].referenceId()==event && receipt.finalTransfer()) return receipt
        return transferUpdate(events,event) ?: throw Problem(502,"Не удалось подтвердить решение. Обновите хронику.")
    }

    private suspend fun transferUpdate(events:String,event:Long):JsonObject? {
        val raw=http.call("$events?after=$event&limit=1")
        val updates=runCatching { WireJson.parseToJsonElement(raw).objectValue()["updates"].arrayValue() }.getOrNull()
        val row=updates?.filterIsInstance<JsonObject>()?.singleOrNull { it["id"].referenceId()==event }
        if (row==null || row.text("type")!="item_transfer") return null
        return row["data"].objectValue().takeIf { it.finalTransfer() }
    }

    private fun JsonObject.finalTransfer() = text("status") in setOf("accepted","rejected")
}

internal fun applicationTarget(row: JsonObject):JsonObject? {
    val kind=row.text("kind")
    if (kind=="character" && row.text("charUuid").matches(Regex("[a-zA-Z0-9_-]{1,128}")))
        return buildJsonObject { put("kind",kind);put("charUuid",row.text("charUuid")) }
    val encounter=row["encounterId"].referenceId()
    val uid=row.text("npcUid")
    if (kind=="npc" && encounter!=null && encounter>0 && uid.isNotBlank() && uid.length<=200)
        return buildJsonObject { put("kind",kind);put("npcUid",uid);put("encounterId",encounter) }
    return null
}
