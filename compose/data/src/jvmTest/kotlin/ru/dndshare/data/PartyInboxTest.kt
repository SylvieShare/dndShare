package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlin.test.*
import ru.dndshare.client.model.*
import ru.dndshare.client.character.*
import kotlinx.serialization.json.*

class PartyInboxTest {
    private val transfers=Response(200,"""{"transfers":[
      {"id":10,"recipientCharUuid":"hero","status":"pending"},
      {"id":10,"recipientCharUuid":"hero","status":"pending"},
      {"id":11,"recipientCharUuid":"other","status":"pending"},
      {"id":12,"recipientCharUuid":"hero","status":"accepted"}
    ]}""")
    private val messages=Response(200,"""{"events":[
      {"id":1,"type":"chat_message","data":{"senderCharUuid":"other","recipientCharUuid":"hero"}},
      {"id":2,"type":"chat_message","data":{"senderCharUuid":"hero","recipientCharUuid":"other"}},
      {"id":3,"type":"rps_challenge","data":{"senderCharUuid":"hero","recipientCharUuid":"other","status":"choosing","senderReady":false}},
      {"id":4,"type":"rps_challenge","data":{"senderCharUuid":"other","recipientCharUuid":"hero","status":"choosing","recipientReady":true}},
      {"id":5,"type":"rps_challenge","data":{"senderCharUuid":"other","recipientCharUuid":"hero","status":"completed"}},
      {"id":6,"type":"rps_challenge","data":{"senderCharUuid":"other","recipientCharUuid":"hero","status":"pending"}},
      {"id":7,"type":"rps_challenge","data":{"senderCharUuid":"other","recipientCharUuid":"unrelated","status":"choosing"}}
    ]}""")

    private fun api(a:Response,b:Response)=Transport { path,method,_ ->
        assertEquals("GET",method)
        when(path) {
            "/api/char/hero/item-transfers" -> a
            "/api/char/hero/interactions?sessionUuid=table" -> b
            else -> error(path)
        }
    }
    @Test fun countsOnlyUnresolvedIncomingOffersMessagesAndPendingDecisions()=runTest {
        val inbox=api(transfers,messages).partyInbox("hero","table")
        assertEquals(4,inbox.count)
        assertFalse(inbox.partial)
        assertEquals(listOf("1","3","6"),inbox.events.map { it.text("id") })
        assertEquals("10",inbox.offers.single().text("id"))
    }
    @Test fun partialHistoryStillShowsOffersButRevocationHidesThem()=runTest {
        val inbox=api(transfers,Response(503)).partyInbox("hero","table")
        assertTrue(inbox.partial)
        assertEquals(1,inbox.count)
        val revoked=assertFailsWith<Problem> { api(transfers,Response(403)).partyInbox("hero","table") }
        assertEquals(403,revoked.status)
        assertFailsWith<Problem> { api(Response(0),Response(500)).partyInbox("hero","table") }
        assertFailsWith<IllegalArgumentException> { api(transfers,messages).partyInbox("hero","invalid/context") }
    }

    @Test fun noTransferDecisionWhileTheSheetHasAnUnresolvedAction()=runTest {
        val db=Memory()
        val (_,space)=login(Transport { path,_,_ ->
            if (path.endsWith("checkAuth")) alice else error("Unexpected call $path")
        },db)
        val view=SessionView(Campaign("table","Партия","active"),"player","hero")
        for (command in listOf("spell-action","red-roll","d20-roll")) {
            db.rows["account:7:$command:hero"]="{}"
            assertEquals(409,assertFailsWith<Problem> { space.exchange.resolve(view,1,true) }.status)
            assertEquals(409,assertFailsWith<Problem> { space.exchange.coins(view,"peer",1,3,2) }.status)
            db.rows.remove("account:7:$command:hero")
        }
    }

    @Test fun activeRoundIsFoundOutsideTheRecentPageAndItsResultCanBeReloaded()=runTest {
        val path="/api/char/hero/interactions?sessionUuid=table"
        val calls=mutableListOf<String>()
        var finished=false
        val network=Transport { url,_,_ ->
            calls+=url
            when(url) {
                "/api/user/checkAuth" -> alice
                path -> if(finished) Response(200,"""{"events":[]}""") else Response(200,"""{"events":[
                    {"id":91,"type":"rps_challenge","data":{"senderCharUuid":"stranger","recipientCharUuid":"hero","status":"pending"}},
                    {"id":12,"type":"rps_challenge","data":{"senderCharUuid":"hero","recipientCharUuid":"peer","status":"choosing","senderReady":true}}]}""")
                path+"&peer=peer" -> Response(200,"""{"events":[{"id":21,"type":"chat_message"}],"hasMore":true}""")
                path+"&peer=peer&before=21" -> Response(200,"""{"events":[{"id":12,"type":"rps_challenge","data":{"senderCharUuid":"hero","recipientCharUuid":"peer","status":"completed"}}]}""")
                else -> error(url)
            }
        }
        val exchange=login(network,Memory()).second.exchange
        val view=SessionView(Campaign("table","Партия","active"),"player","hero")
        calls.clear()
        assertEquals("12",exchange.round(view,"peer",null).text("id"))
        assertEquals(listOf(path),calls)
        finished=true
        val result=exchange.round(view,"peer",12L)
        assertEquals("completed",result["data"].objectValue().text("status"))
        assertEquals(path+"&peer=peer&before=21",calls.last())
    }

    @Test fun largeTransferUsesActualCurrencyAndRetriesExactlyOnceWithoutRecheckingSpentFunds()=runTest {
        val db=Memory()
        val sent=mutableListOf<String>()
        val sheet=CharacterSheet("DND5",7,Json.parseToJsonElement(
            """{"values":{"money":{"amounts":{"72":4000000001}}}}""").jsonObject,7)
        val network=Transport { path,_,body ->
            when {
                path.endsWith("checkAuth") -> alice
                path=="/api/char/hero" -> Response(200,WireJson.encodeToString(sheet))
                path=="/api/char/hero/money-transfers" -> {
                    sent.add(requireNotNull(body))
                    if (sent.size==1) Response(0) else {
                        val packet=Json.parseToJsonElement(requireNotNull(body)).jsonObject
                        Response(200,buildJsonObject {
                            put("event",buildJsonObject {
                                put("id",9); put("type","money_transfer")
                                put("clientActionId",packet.text("clientActionId"))
                                put("data",JsonObject(packet+("senderCharUuid" to JsonPrimitive("hero"))))
                            })
                        }.toString())
                    }
                }
                else -> error(path)
            }
        }
        val view=SessionView(Campaign("table","Партия","active"),"player","hero")
        val exchange=login(network,db).second.exchange
        assertEquals(409,assertFailsWith<Problem> { exchange.coins(view,"peer",7,72,4000000002L) }.status)
        assertEquals(409,assertFailsWith<Problem> { exchange.coins(view,"peer",7,3,1) }.status)
        assertTrue(sent.isEmpty())
        assertFailsWith<Problem> { exchange.coins(view,"peer",7,72,4000000001L) }
        val again=login(network,db).second.exchange
        again.retry(view,assertNotNull(again.pending(view)))
        assertNull(again.pending(view))
        assertEquals(2,sent.size)
        assertEquals(sent.first(),sent.last())
        val payload=Json.parseToJsonElement(sent.first()).jsonObject
        assertEquals(4000000001L,payload.getValue("amount").jsonPrimitive.long)
        assertEquals(72L,payload.getValue("currencyId").jsonPrimitive.long)
        assertTrue(payload.text("clientActionId").isNotBlank())
    }

    @Test fun lostTransferDecisionResumesExactlyTheSameActionAndChecksTheRecipient()=runTest {
        for ((actor,accept) in listOf("recipient" to true,"recipient" to false,"sender" to false)) {
            val db=Memory()
            val writes=mutableListOf<String>()
            val view=SessionView(Campaign("table","Партия","active"),"player",actor)
            val api=Transport { path,method,raw ->
                when {
                    path.endsWith("checkAuth") -> alice
                    path=="/api/char/$actor/item-transfers/87/resolve" && method=="POST" -> {
                        writes+=requireNotNull(raw)
                        val status=if (accept) "accepted" else "rejected"
                        val id=if (writes.size==2) 99 else 87
                        if (writes.size==1) Response(0) else Response(200,
                            """{"transfer":{"id":$id,"recipientCharUuid":"recipient","senderCharUuid":"sender","status":"$status"}}""")
                    }
                    else -> error(path)
                }
            }
            val repo=login(api,db).second.exchange
            assertEquals(0,assertFailsWith<Problem> { repo.resolve(view,87,accept) }.status)
            val next=login(api,db).second.exchange
            val pending=assertNotNull(next.pendingTransfer("table",actor))
            assertNull(next.pendingTransfer("another",actor))
            assertEquals(409,assertFailsWith<Problem> { next.resolve(view,88,false) }.status)
            assertEquals(502,assertFailsWith<Problem> { next.retry(view,pending) }.status)
            assertEquals(pending,next.pending(view))
            val receipt=assertNotNull(next.retry(view,pending))
            assertEquals(87L,receipt["id"].referenceId())
            assertEquals(3,writes.size)
            assertEquals(if(accept) "accept" else "reject",Json.parseToJsonElement(writes.distinct().single()).jsonObject.text("decision"))
            assertNull(next.pending(view))
            assertEquals(409,assertFailsWith<Problem> { next.retry(view,pending) }.status)
        }
    }

    @Test fun unverifiableTransfersStayPendingUntilTheCorrectReceiptArrives()=runTest {
        val db=Memory()
        val sheet=CharacterSheet("DND5",7,Json.parseToJsonElement(
            """{"values":{"money":{"amounts":{"72":10}},"weapon":[{"uid":"blade"}]}}""").jsonObject,1)
        val view=SessionView(Campaign("table","Партия","active"),"player","hero")
        val item=mutableListOf<String>()
        val money=mutableListOf<String>()
        val api=Transport { path,_,raw ->
            when {
                path.endsWith("checkAuth") -> alice
                path=="/api/char/hero" -> Response(200,WireJson.encodeToString(sheet))
                path.endsWith("/item-transfers") -> {
                    item+=requireNotNull(raw)
                    val uid=if (item.size==1) "other" else "blade"
                    Response(200,"""{"transfer":{"id":17,"status":"pending","source":"weapon","entry":{"uid":"$uid"},
                        "purpose":"transfer","senderCharUuid":"hero","recipientCharUuid":"","addressedToDm":true}}""")
                }
                path.endsWith("/money-transfers") -> {
                    money+=requireNotNull(raw)
                    val token=Json.parseToJsonElement(raw).jsonObject.text("clientActionId")
                    val amount=if (money.size==1) 3 else 4
                    Response(200,"""{"event":{"id":91,"type":"money_transfer","clientActionId":"$token",
                        "data":{"senderCharUuid":"hero","recipientCharUuid":"peer","currencyId":72,"amount":$amount}}}""")
                }
                else -> error(path)
            }
        }
        val repo=login(api,db).second.exchange
        assertEquals(502,assertFailsWith<Problem> { repo.give(view,"dm",1,"weapon","blade","Клинок") }.status)
        val saved=assertNotNull(repo.pending(view))
        val restored=login(api,db).second.exchange
        for (other in listOf(
            view.copy(myRole="gm",myCharUuid=null),
            view.copy(myCharUuid="peer"),
            view.copy(session=Campaign("another","Другой стол","active")),
        )) {
            assertNull(restored.pending(other))
            assertEquals(409,assertFailsWith<Problem> { restored.retry(other,saved) }.status)
            assertEquals(saved,restored.pending(view))
        }
        assertEquals(1,item.size)
        restored.retry(view,saved)
        assertEquals(2,item.size)
        assertEquals(item.first(),item.last())
        assertNull(repo.pending(view))
        assertEquals(502,assertFailsWith<Problem> { repo.coins(view,"peer",1,72,4) }.status)
        val again=login(api,db).second.exchange
        again.retry(view,assertNotNull(again.pending(view)))
        assertEquals(money.first(),money.last())
        assertNull(again.pending(view))
    }

    @Test fun retryCanClearOnlyTheSameRecipientsUnchangedDraft() {
        val sent=PendingExchange(ExchangeKind.Message,"hero",null,buildJsonObject {
            put("type","chat_message");put("recipientCharUuid","friend");put("message","Жду")
        },"Сообщение")
        assertTrue(sent.matchesMessage("friend"," Жду "))
        assertFalse(sent.matchesMessage("other","Жду"))
        assertFalse(sent.matchesMessage("friend","Жду у башни"))
    }
}
