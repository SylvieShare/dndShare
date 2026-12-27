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
                    if (sent.size==1) Response(0) else Response(200,"{}")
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

    @Test fun retryCanClearOnlyTheSameRecipientsUnchangedDraft() {
        val sent=PendingExchange(ExchangeKind.Message,"hero",null,buildJsonObject {
            put("type","chat_message");put("recipientCharUuid","friend");put("message","Жду")
        },"Сообщение")
        assertTrue(sent.matchesMessage("friend"," Жду "))
        assertFalse(sent.matchesMessage("other","Жду"))
        assertFalse(sent.matchesMessage("friend","Жду у башни"))
    }
}
