package ru.dndshare.data

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

/** A successful HTTP status is insufficient to clear a reservation or a wallet command. */
internal fun PendingExchange.transferReceipt(raw: String): JsonObject {
    fun invalid(): Nothing = throw Problem(502,"Сервер не подтвердил передачу. Проверьте отправку ещё раз.")
    val reply = runCatching { WireJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: invalid()
    if (kind==ExchangeKind.Money) {
        val event = reply["event"].objectValue()
        val data = event["data"].objectValue()
        if ((event["id"].referenceId() ?: 0) <= 0 || event.text("type")!="money_transfer" ||
            event.text("clientActionId")!=body.text("clientActionId") || data.text("senderCharUuid")!=sender ||
            data.text("recipientCharUuid")!=body.text("recipientCharUuid") ||
            data["amount"]!=body["amount"] || data["currencyId"]!=body["currencyId"]) invalid()
        return event
    }
    val transfer=reply["transfer"].objectValue()
    val id=transfer["id"].referenceId() ?: invalid()
    if (id<=0 || transfer.text("status") !in setOf("pending","accepted","rejected")) invalid()
    when (kind) {
        ExchangeKind.Item -> {
            val target = body.text("recipientCharUuid")
            val rightTarget = if (target=="dm") transfer["addressedToDm"]==JsonPrimitive(true)
                else transfer.text("recipientCharUuid")==target
            if (!rightTarget || transfer.text("senderCharUuid")!=sender || transfer.text("purpose")!="transfer" ||
                transfer.text("source")!=body.text("source") ||
                transfer["entry"].objectValue().text("uid")!=body.text("entryUid")) invalid()
        }
        ExchangeKind.Decision -> {
            val accept = body.text("decision")=="accept"
            if (id.toString()!=entry || transfer.text("status")!=(if (accept) "accepted" else "rejected") ||
                (transfer.text("recipientCharUuid")!=sender && (accept || transfer.text("senderCharUuid")!=sender))) invalid()
        }
        else -> invalid()
    }
    return transfer
}
