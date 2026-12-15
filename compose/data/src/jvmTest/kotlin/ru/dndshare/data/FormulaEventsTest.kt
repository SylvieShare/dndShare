package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class FormulaEventsTest {
    private val session=CharacterSession("table","Побережье")
    private val action="31002200-0000-4000-8000-000000000022"
    private val request=SheetRollRequest("Эффект","damage",formula="1d8",sourceItemId=56,sourceName="Волна",
        eventData=Json.parseToJsonElement("""{"castId":"first","entryKey":"wave","unrelated":"ignore"}""").jsonObject)
    private val roll=SheetRollResult("Эффект","normal",listOf(6),null,0,total=6,expression="1d8",
        parts=listOf(buildJsonObject { put("kind","dice");put("sides",8);put("sum",6) }))
    private fun receipt(id:String=action)=Response(201,"""{"event":{"actorCharUuid":"hero","clientActionId":"$id","id":43,"type":"dice_roll"}}""")

    @Test fun resultIsLocallyDurableAndReplayedExactlyOnceAfterLostResponse()=runTest {
        val db=Memory()
        val sent=mutableListOf<String>()
        val api=Transport { path,method,text ->
            if (path.endsWith("checkAuth")) alice else {
                assertEquals("/api/sessions/table/events",path)
                assertEquals("POST",method)
                assertTrue(db.rows.containsKey("account:7:formula:hero"))
                sent+=requireNotNull(text)
                if (sent.size==1) Response(0) else receipt()
            }
        }
        val (client,workspace)=login(api,db)
        val repo=workspace.formulaEvents
        assertFailsWith<Problem> { repo.publish("hero",session,request,roll,action) }
        val pending=assertNotNull(repo.pending("hero"))
        assertEquals("6",pending.total)
        assertEquals(setOf(action),client.account.pendingTableCommands())
        assertFailsWith<Problem> { client.account.logout() }
        val second=login(api,db).second.formulaEvents
        assertFailsWith<Problem> { second.publish("hero",session.copy(uuid="other"),request,roll,action) }
        assertFailsWith<Problem> { second.retry("other",pending) }
        second.retry("hero",pending)
        assertNull(second.pending("hero"))
        assertFailsWith<Problem> { second.retry("hero",pending) }
        assertTrue(client.account.pendingTableCommands().isEmpty())
        assertEquals(2,sent.size)
        assertEquals(sent[0],sent[1])
        val body=Json.parseToJsonElement(sent.first()).jsonObject
        assertEquals(action,body.text("clientActionId"))
        assertEquals("hero",body.text("actorCharUuid"))
        val data=body["data"].objectValue()
        assertNull(data["unrelated"])
        assertEquals(JsonPrimitive(true),data["damageRoll"])
        assertEquals("first",data.text("castId"))
        assertEquals("Волна",data["source"].objectValue().text("name"))
        assertEquals(JsonArray(roll.parts),data["result"].objectValue()["parts"])
    }

    @Test fun incompatibleReceiptCannotEraseResultAndRevocationStopsDelivery()=runTest {
        var calls=0
        val api=Transport { path,_,_ ->
            if (path.endsWith("checkAuth")) alice else if (++calls==1) receipt("other") else Response(403)
        }
        val events=login(api,Memory()).second.formulaEvents
        assertFailsWith<IllegalArgumentException> { events.publish("hero",session,request.copy(formula=null),roll,action) }
        assertFailsWith<IllegalArgumentException> { events.publish("hero",session,request,roll.copy(selected=2),action) }
        assertFailsWith<IllegalArgumentException> { events.publish("hero",session,request,roll,"invalid") }
        assertEquals(0,calls)
        assertEquals(502,assertFailsWith<Problem> { events.publish("hero",session,request,roll,action) }.status)
        val pending=assertNotNull(events.pending("hero"))
        assertEquals(403,assertFailsWith<Problem> { events.retry("hero",pending) }.status)
        assertNull(events.pending("hero"))
    }

    @Test fun announceFixedSaveWithoutInventingASecondRoll()=runTest {
        val records=mutableListOf<JsonObject>()
        val network=Transport { path,_,body ->
            if (path.endsWith("checkAuth")) alice else {
                val event=Json.parseToJsonElement(requireNotNull(body)).jsonObject
                records+=event
                Response(201,buildJsonObject {
                    put("event",JsonObject(event+("id" to JsonPrimitive(712))))
                }.toString())
            }
        }
        val events=login(network,Memory()).second.formulaEvents
        val save=Json.parseToJsonElement("""{"source":{"itemId":99,"name":"Лабиринт"},
            "entryKey":"lab","savingThrow":{"dc":12,"ability":4,"condition":"На выходе","results":[]}}""").jsonObject
        val notice=SpellSaveNotice("Выход","Спасбросок: Лабиринт",save)
        events.announce("hero",session,notice,action)
        assertEquals("spell_used",records.single().text("type"))
        assertEquals(save,records.single()["data"])
        assertNull(events.pending("hero"))
        assertFailsWith<IllegalArgumentException> { events.announce("hero",session,
            notice.copy(data=JsonObject(save- "savingThrow")),action) }
        assertEquals(1,records.size)
    }
}
