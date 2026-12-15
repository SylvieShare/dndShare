package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class SequenceCommandsTest {
    private val master=SessionView(Campaign("table","Порт","active"),"gm")
    private val player=master.copy(myRole="player",myCharUuid="bard")
    private val target=buildJsonObject {
        put("kind","character");put("charUuid","hero");put("key","char:hero");put("name","Лира")
        put("snapshot",buildJsonObject { put("private",true) })
    }

    private fun cast(status:String, revision:Int=1,request:String?=null,author:Int=8,owner:Int=7,
                     used:Boolean=false,impact:Boolean=false,finished:Boolean=false):SpellSequence {
        val json=buildJsonObject {
            put("id",56);put("authorUserId",author);put("sessionOwnerUserId",owner)
            put("data",buildJsonObject { put("sequence",buildJsonObject {
                put("revision",revision);put("instances",2);put("projectile",1);put("finished",finished)
                if (request!=null) put("requests",buildJsonObject { put(request,"confirmed") })
                put("hits",buildJsonArray {
                    if (used) add(buildJsonObject {put("status","ready");put("target",target)})
                    add(buildJsonObject {
                        put("status",status)
                        if (status!="target") put("target",target)
                        put("attack",buildJsonObject {
                            put("parts",buildJsonArray {add(buildJsonObject {
                                put("sides",20);put("rolls",JsonArray(listOf(JsonPrimitive(7),JsonPrimitive(20))))
                                put("keptIndex",1)
                            })})
                        })
                        if (status=="choice") put("choices",buildJsonArray {add(buildJsonObject {put("id",3)})})
                        if (status=="ready") { put("canContinue",true);put("damageRoll",true) }
                        if (impact) put("impacts",buildJsonArray {add(buildJsonObject {put("key","char:hero")})})
                    })
                })
            }) })
        }
        return requireNotNull(SpellSequence.read(json))
    }

    @Test fun lostResponseReusesChoiceAndPreventsASimultaneousStep()=runTest {
        val db=Memory()
        val sent=mutableListOf<String>()
        val network=Transport { path,_,body ->
            if (path.endsWith("checkAuth")) alice else {
                assertEquals("/api/sessions/table/events/56/sequence",path)
                sent+=requireNotNull(body)
                if (sent.size==1) Response(0) else {
                    val request=WireJson.parseToJsonElement(body).jsonObject
                    val uid=request.text("clientActionId")
                    assertEquals(1,request["revision"].number())
                    assertEquals("hit",request.text("action"))
                    assertEquals(JsonPrimitive(true),request["critical"])
                    Response(200,buildJsonObject { put("event",cast("choice",2,uid).event) }.toString())
                }
            }
        }
        val (client,first)=login(network,db)
        val attack=cast("attack")
        assertTrue(attack.critical)
        assertEquals(0,assertFailsWith<Problem> {
            first.sequences.submit(master,attack,SequenceStep.Hit,critical=true)
        }.status)
        assertEquals(1,client.account.pendingTableCommands().size)
        assertEquals(409,assertFailsWith<Problem> { client.account.logout() }.status)
        val second=login(network,db).second.sequences
        assertEquals(409,assertFailsWith<Problem> { second.submit(master,attack,SequenceStep.Miss) }.status)
        val pending=assertNotNull(second.pending(master))
        val response=second.retry(master,pending)
        assertEquals(sent[0],sent[1])
        assertTrue(response.can(SequenceStep.Choose))
        assertFalse(response.can(SequenceStep.Jump))
        assertNull(second.pending(master))
        assertTrue(client.account.pendingTableCommands().isEmpty())
    }

    @Test fun restrictChoicesAndIgnoreRepeatedTargets()=runTest {
        val repo=login(Transport { p,_,body ->
            if(p.endsWith("checkAuth")) alice else {
                val json=WireJson.parseToJsonElement(requireNotNull(body)).jsonObject
                assertEquals(3,json["typeId"].number())
                val event=cast("ready",2,json.text("clientActionId"),7,8)
                Response(200,buildJsonObject {put("event",event.event)}.toString())
            }
        },Memory()).second.sequences
        val choice=cast("choice",author=7,owner=8)
        assertFailsWith<IllegalArgumentException>{repo.submit(player,choice,SequenceStep.Hit)}
        assertFailsWith<IllegalArgumentException>{repo.submit(player,choice,SequenceStep.Choose,type=4)}
        assertFailsWith<IllegalArgumentException>{repo.submit(player,cast("choice",owner=9),SequenceStep.Choose,type=3)}
        assertFailsWith<IllegalArgumentException>{repo.submit(master,cast("target",used=true),SequenceStep.Target,target=target)}
        val result=repo.submit(player,choice,SequenceStep.Choose,type=3)
        assertTrue(result.can(SequenceStep.Projectile))
        assertTrue(result.can(SequenceStep.Jump))
        assertFailsWith<IllegalArgumentException>{repo.submit(player,result,SequenceStep.Jump)}
    }

    @Test fun impactUsesOnlyConfirmedIdentityAndSurvivesCompletion()=runTest {
        val repo=login(Transport { p,_,body ->
            if(p.endsWith("checkAuth")) alice else {
                assertEquals("/api/sessions/table/impacts",p)
                val json=WireJson.parseToJsonElement(requireNotNull(body)).jsonObject
                assertEquals(0,json["sequenceIndex"].number(-1))
                assertEquals(56,json["eventId"].number())
                val selected=json["targets"].arrayValue().single().jsonObject["target"].objectValue()
                assertEquals(setOf("charUuid","kind"),selected.keys)
                assertFalse("amount" in json)
                Response(200,buildJsonObject {put("event",cast("ready",impact=true,finished=true).event)}.toString())
            }
        },Memory()).second.sequences
        val final=cast("ready",finished=true)
        assertFalse(final.can(SequenceStep.Projectile))
        val applied=repo.submit(master,final,SequenceStep.Apply,index=0)
        assertFalse(applied.can(SequenceStep.Apply,0))
        assertEquals(applied,final.newer(applied))
        assertSame(applied,applied.newer(final))
        assertFailsWith<IllegalArgumentException>{repo.submit(master,applied,SequenceStep.Apply,index=0)}
    }

    @Test fun staleStepClearsOnlyItsOwnCommandAndMalformedReceiptIsRetained()=runTest {
        var result=Response(400)
        val repo=login(Transport { path,_,_-> if(path.endsWith("checkAuth")) alice else result },Memory()).second.sequences
        assertFailsWith<Problem>{repo.submit(master,cast("attack"),SequenceStep.Miss)}
        assertNull(repo.pending(master))
        result=Response(200,buildJsonObject {put("event",cast("miss",3,"unrelated").event)}.toString())
        assertEquals(502,assertFailsWith<Problem>{repo.submit(master,cast("attack"),SequenceStep.Miss)}.status)
        assertNotNull(repo.pending(master))
    }
}
