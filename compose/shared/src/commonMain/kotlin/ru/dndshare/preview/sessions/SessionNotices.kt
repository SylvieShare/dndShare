package ru.dndshare.preview.sessions

import androidx.compose.runtime.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.LiveSession
import ru.dndshare.data.PartyInbox
import ru.dndshare.preview.*

@Composable
internal fun SessionNotices(
    session: String?,live: LiveSession,reading: Boolean,inbox: PartyInbox? = null,
    character: String? = null,onRound: ((String)->Unit)? = null,onChoice: ((Long)->Unit)? = null,open: (String?) -> Unit,
) {
    val user = LocalSpace.current.user?.id ?: return
    if (session == null) return
    val notices = LocalNotices.current
    val latest by rememberUpdatedState(open)
    val game by rememberUpdatedState(onRound)
    val choice by rememberUpdatedState(onChoice)
    val feed = remember(session,user,notices,character) {
        SessionNoticeFeed(session,user,notices,character,{ peer -> game?.invoke(peer) ?: latest(peer) },
            onChoice={ id -> choice?.invoke(id) ?: latest(null) }) { latest(it) }
    }
    DisposableEffect(feed) { onDispose { feed.clear() } }
    LaunchedEffect(feed,live.events,live.connected,live.revoked,reading,inbox) {
        if (live.revoked) feed.clear()
        else feed.accept(live.events.takeIf { live.connected },inbox,reading)
    }
}

internal fun JsonObject.pendingSpellChoice(user:Long?,character:String?):SpellSequence? {
    if (user==null || text("type")!="dice_roll" || get("authorUserId").referenceId()!=user ||
        (character!=null && text("actorCharUuid")!=character)) return null
    return SpellSequence.read(this)?.takeIf { it.can(SequenceStep.Choose) && it.choices.isNotEmpty() }
}

internal fun SpellSequence.choiceTitle():String =
    event["data"].objectValue()["source"].objectValue().text("name").ifBlank { event.text("action") }
        .ifBlank { "Заклинание" } + if (count>1) " · Снаряд $projectile из $count" else ""

/** Merge the live chronicle and the sheet inbox. Only the live source owns event revisions. */
internal class SessionNoticeFeed(
    session: String,private val user: Long,private val notices: NoticeCenter,
    private val character: String?,private val onRound: ((String)->Unit)? = null,private val onChoice: ((Long)->Unit)? = null,private val open: (String?) -> Unit,
) {
    private val scope="session:$session:"
    private val seen=mutableMapOf<String,JsonObject>()
    private var initialized=false

    fun clear() { notices.entries.removeAll { it.key?.startsWith(scope)==true } }

    fun accept(events: List<JsonObject>?,inbox: PartyInbox?,reading: Boolean) {
        if (reading) clear()
        if (events!=null) {
            for (event in events) {
                val id=event["id"].referenceId()?.takeIf { it>0 }?.toString() ?: continue
                val previous=seen.put(id,event)
                if (previous!=null && sameNotice(previous,event)) continue
                deliver(id,event,reading,initial=!initialized)
            }
            val retained=events.mapTo(mutableSetOf()) { it.text("id") }
            for ((id,prior) in seen) if (id !in retained && prior.pendingSpellChoice(user,character)!=null)
                notices.entries.removeAll { it.key==scope+id }
            seen.keys.retainAll(retained)
            initialized=true
        }
        if (inbox==null) return
        for (offer in inbox.offers) {
            val id=offer["eventId"].referenceId()?.takeIf { it>0 }?.toString() ?: continue
            if (id in seen || offer.text("status")!="pending" || offer["recipientUserId"].referenceId()!=user ||
                offer["authorUserId"].referenceId()==null) continue
            val data=JsonObject(offer + ("count" to (offer["entry"].objectValue()["count"] ?: JsonPrimitive(1))))
            val event=buildJsonObject {
                put("type","item_transfer")
                put("action",when {
                    offer.text("purpose")!="use" -> "Передача предмета"
                    offer.isSpellApplication() -> "Эффект заклинания"
                    else -> "Применение предмета"
                })
                put("actorName",offer.text("senderName"))
                put("authorUserId",offer.getValue("authorUserId"))
                put("recipientUserId",user)
                put("data",data)
            }
            deliver(id,event,reading,initial=false)
        }
        for (event in inbox.events) {
            val id=event["id"].referenceId()?.takeIf { it>0 }?.toString() ?: continue
            if (event.text("type") !in setOf("chat_message","rps_challenge")) continue
            val current=seen[id]
            if (current!=null && !sameNotice(current,event)) continue
            deliver(id,event,reading,initial=false)
        }
    }

    private fun deliver(id:String,event:JsonObject,reading:Boolean,initial:Boolean) {
        val key=scope+id
        val data=event["data"].objectValue()
        val type=event.text("type")
        val author=event["authorUserId"].referenceId()
        val actor=if (type=="rps_challenge") data["resolvedByUserId"].referenceId() ?: author else author
        val recipient=event["recipientUserId"].referenceId()==user
        val owner=event["sessionOwnerUserId"].referenceId()==user
        val status=data.text("status")
        val pending=status in setOf("","pending","choosing")
        val interaction=type=="chat_message" || type=="rps_challenge"
        val offer=pending && (type=="item_transfer" || interaction)
        val application=if (type=="item_transfer" && recipient && status=="accepted" &&
            data.text("purpose")=="use" && data["autoAccepted"]==JsonPrimitive(true))
            data["applicationResult"] as? JsonObject else null
        val phase=if(type=="rps_challenge") listOf(status,data.text("senderReady"),data.text("recipientReady")).joinToString(":") else ""
        val delivery="$user:$key:$phase"
        if (!offer) notices.entries.removeAll { it.key==key }
        val cast=event.pendingSpellChoice(user,character)
        if (cast!=null) {
            if (notices.firstDelivery("$user:$key:choice:"+cast.revision) && !reading) {
                notices.post(AppNotice("Выберите тип урона",cast.choiceTitle(),key=key,duration=12000,
                    action="Открыть хронику",open={ onChoice?.invoke(cast.id) ?: open(null) }))
            }
            return
        }
        if (actor==user || author==null || author<=0) return
        if (initial && !(recipient && !owner && pending && type in setOf("item_transfer","rps_challenge"))) return
        val peer=if (character!=null && interaction) interactionPeer(data,character) else null
        val action=when {
            character==null -> "Открыть хронику"
            peer==null -> "Открыть события"
            type=="chat_message" -> "Открыть чат"
            pending -> "Ответить на вызов"
            else -> "Посмотреть результат"
        }
        if (type=="money_transfer") {
            if (!reading) moneyNotice(event,user)?.let { text ->
                notices.post(AppNotice("Передача денег",text,key=key,action=action,open={open(null)}))
            }
            return
        }
        if (!owner && !(interaction && (recipient || author==user)) &&
            !(type=="item_transfer" && recipient && pending) && application==null) return
        if (offer && !notices.firstDelivery(delivery)) return
        if (reading) return
        val title=if(application!=null) "Применено · "+transferContent(data)
            else event.text("action").ifBlank { "Событие сессии" }
        val name=event.text("actorName").ifBlank { event.text("authorName") }
        val result=data["result"].objectValue()
        val total=result.text("total").takeIf { it.toDoubleOrNull()?.isFinite()==true && owner && !redEffectOnly(data) }
        val message=listOf(name,
            when {
                application!=null -> ""
                type=="item_transfer" -> transferContent(data)
                data["red"] is JsonObject -> redEventOutcome(data)
                else -> data.text("message").ifBlank { data.label() }
            },
            when(status) {
                "pending" -> "Ожидает решения"
                "accepted" -> if (application==null) "Принято" else ""
                "rejected" -> "Отклонено"
                else -> ""
            }).filter(String::isNotBlank).joinToString(" · ")
        notices.post(AppNotice(title,message,total,key=key,
            duration=if(type=="item_transfer") 10000 else 6000,action=action,open={
                if (peer!=null && type=="rps_challenge" && onRound!=null) onRound.invoke(peer) else open(peer)
            },
            parts=redEventParts(data),application=application))
    }
}

internal fun interactionPeer(data:JsonObject,character:String):String? {
    val sender=data.text("senderCharUuid")
    val recipient=data.text("recipientCharUuid")
    return when (character) {
        sender -> recipient
        recipient -> sender
        else -> null
    }?.takeIf { it.isNotBlank() && it!=character }
}

internal fun sameNotice(previous: JsonObject, current: JsonObject): Boolean =
    previous["type"] == current["type"] && previous["action"] == current["action"] &&
        previous["data"] == current["data"]

internal fun moneyNotice(event: JsonObject, viewer: Long): String? {
    if (event.text("type") != "money_transfer" || event["authorUserId"].referenceId() == viewer) return null
    if (event["recipientUserId"].referenceId() != viewer && event["sessionOwnerUserId"].referenceId() != viewer) return null
    val data = event["data"].objectValue()
    val amount = data["amount"].referenceId()?.takeIf { it in 1..MAX_WALLET_AMOUNT } ?: return null
    val parties = listOf(data.text("senderName"),data.text("recipientName")).filter(String::isNotBlank)
    return listOf(parties.joinToString(" → "), "$amount " + data.text("currencyName").ifBlank { "монет" })
        .filter(String::isNotBlank).joinToString(" · ")
}

internal fun transferContent(data: JsonObject): String {
    val name = data["source"].objectValue().text("name").ifBlank { data.text("itemName") }
    val count = data["count"].number(1)
    return if (name.isNotBlank() && count > 1) "$name × $count" else name
}
