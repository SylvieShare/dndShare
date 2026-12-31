package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class ItemApplicationTest {
    private fun json(raw:String)=Json.parseToJsonElement(raw).jsonObject
    private val inventory=json("""{"values":{"hp":{"current":7},"items":{"equipped":[],"sections":[
        {"id":"bag","items":[{"uid":"tonic","count":2,"item_id":75}]}]}}}""")
    private val sheet=CharacterSheet("DND5",7,inventory,8)
    private val remedy=CatalogueItem(75,10,"Настой",data=json("""
        {"usable":{"healing":"1d4","note":"До отдыха","choices":[
            {"key":"light","name":"Свет","healing":"2d4+1"},
            {"key":"vigor","name":"Сила","temporary_hp":"1d6"}]}}
    """))
    private val plan=sheet.usableItem("items","tonic",remedy)
    private val room=SessionView(Campaign("table","Побережье","active"),"player","hero",
        participants=listOf(json("""{"charUuid":"other"}""")))
    private fun catalogue(item:CatalogueItem=remedy)=Response(200,buildJsonObject {
        put("items",JsonArray(listOf(WireJson.encodeToJsonElement(item))))
    }.toString())

    @Test fun optionsUseFreshCatalogueAndALimitedStack() {
        assertEquals("2d4+1",plan.chosen("light").text("healing"))
        assertEquals("До отдыха",plan.chosen("vigor").text("note"))
        assertEquals("1d4",plan.chosen("vigor").text("healing"))
        assertEquals(setOf("entryUid","optionKey","source"),plan.fields("light").keys)
        assertFailsWith<IllegalArgumentException> { plan.fields("") }
        for (fields in listOf(""""count":0""",""""count":1000""",""""count":2.5""",
            """"params":{"creation":{"expired":true}}""",""""params":{"magic":{"lost":true}}""")) {
            val value=json("""{"values":{"items":{"equipped":[{"item_id":75,"uid":"a",$fields}]}}}""")
            assertFailsWith<IllegalArgumentException> { sheet.copy(data=value).usableItem("items","a",remedy) }
        }
        val equipped=json("""{"values":{"weapon":[{"uid":"m","item_id":2,"magic_item_id":75}]}}""")
        assertEquals(1,sheet.copy(data=equipped).usableItem("weapon","m",remedy).count)
        assertFailsWith<IllegalArgumentException> { sheet.usableItem("weapon","tonic",remedy) }
    }

    @Test fun aLostSelfUseResponseCannotSpendTwoDosesOrStartAnotherAction()=runTest {
        val db=Memory()
        var current=sheet
        val commands=mutableListOf<String>()
        val network=Transport { path,_,body ->
            when {
                path.endsWith("checkAuth") -> alice
                path=="/api/char/hero" -> Response(200,WireJson.encodeToString(current))
                path=="/api/items/by-ids?ids=75" -> catalogue()
                path=="/api/char/hero/usable-use" -> {
                    commands+=requireNotNull(body)
                    val request=json(body)
                    assertEquals(8,request["version"].number())
                    assertEquals("light",request.text("optionKey"))
                    assertTrue(request.text("clientActionId").isNotBlank())
                    if (commands.size==1) {
                        val applied=inventory.toString().replace("\"count\":2","\"count\":1").replace("\"current\":7","\"current\":11")
                        current=sheet.copy(version=9,data=json(applied))
                        Response(0)
                    } else Response(200,"""{"result":{"healing":{"formula":"2d4+1","total":4,"applied":4,"dice":[1,2]},"effects":[]}}""")
                }
                else -> error(path)
            }
        }
        val (client,space)=login(network,db)
        space.characters.open("hero")
        assertFailsWith<Problem> { space.applications.item("hero",sheet,plan,"light") }
        assertTrue(space.applications.pending("hero"))
        assertFailsWith<Problem> { client.account.logout() }
        val next=login(network,db).second
        assertFailsWith<Problem> { next.applications.concentrate("hero",sheet,spellId=3) }
        assertFailsWith<Problem> { next.characters.synced("hero") }
        val receipt=next.applications.retry("hero")
        assertEquals(2,commands.size)
        assertEquals(commands.first(),commands.last())
        assertEquals(9,receipt.sheet.sheet.version)
        assertEquals(1,receipt.sheet.sheet.usableItem("items","tonic",remedy).count)
        assertEquals(4,receipt.response["result"].objectValue()["healing"].objectValue()["applied"].number())
        assertFalse(next.applications.pending("hero"))
    }

    @Test fun offerUsesOnlySelectedTargetAndOptionAndNoLocalDice()=runTest {
        for (target in listOf("dm","other")) {
            var current=sheet
            var command:JsonObject?=null
            val api=Transport { path,_,body ->
                when {
                    path.endsWith("checkAuth") -> alice
                    path=="/api/items/by-ids?ids=75" -> catalogue()
                    path=="/api/char/hero" -> Response(200,WireJson.encodeToString(current))
                    path=="/api/char/hero/item-transfers" -> {
                        command=json(requireNotNull(body))
                        current=sheet.copy(version=9)
                        Response(200,"""{"transfer":{"id":17,"purpose":"use","senderCharUuid":"hero","recipientCharUuid":"$target","addressedToDm":${target=="dm"},"status":"pending"}}""")
                    }
                    else -> error(path)
                }
            }
            val space=login(api,Memory()).second
            space.characters.open("hero")
            val receipt=space.applications.item("hero",sheet,plan,"vigor",room,target)
            assertEquals(9,receipt.sheet.sheet.version)
            val sent=requireNotNull(command)
            assertEquals("use",sent.text("purpose"))
            assertEquals("vigor",sent.text("optionKey"))
            assertEquals(target,sent.text("recipientCharUuid"))
            assertEquals("table",sent.text("sessionUuid"))
            assertTrue(setOf("count","result","healing","effects","dice").intersect(sent.keys).isEmpty())
        }
    }

    @Test fun changedMechanicsWrongRolesAndUnknownPlayersStopBeforeAnyPost()=runTest {
        val api=Transport { path,method,_ ->
            assertEquals("GET",method)
            if (path.endsWith("checkAuth")) alice else catalogue(remedy.copy(name="Новый вариант"))
        }
        val service=login(api,Memory()).second.applications
        assertEquals(409,assertFailsWith<Problem> { service.item("hero",sheet,plan,"light") }.status)
        for (who in listOf("hero","absent")) {
            assertFailsWith<IllegalArgumentException> { service.item("hero",sheet,plan,"light",room,who) }
        }
        val blocked=room.copy(session=room.session.copy(settings=json("""{"interactions":{"potions":false}}""")))
        assertFailsWith<IllegalArgumentException> { service.item("hero",sheet,plan,"light",blocked,"other") }
        assertFailsWith<IllegalArgumentException> { service.item("hero",sheet,plan,"light",room.copy(myRole="gm"),"dm") }
        assertFalse(service.pending("hero"))
    }

    @Test fun masterReconcilesOnlyTheExactFinalTransferWithoutAnotherWrite()=runTest {
        val master=room.copy(myRole="gm",myCharUuid=null)
        val updates="/api/sessions/table/events?after=16&limit=1"
        val calls=mutableListOf<String>()
        var reply=Response(409)
        var row="""{"id":16,"type":"item_transfer","data":{"status":"rejected"}}"""
        val api=Transport { path,method,_ ->
            if (path.endsWith("checkAuth")) alice else {
                calls+="$method $path"
                if (path==updates) Response(200,"""{"updates":[$row]}""") else reply
            }
        }
        val repo=login(api,Memory()).second.exchange
        assertFailsWith<IllegalArgumentException>{repo.approve(room,16)}
        assertTrue(calls.isEmpty())
        assertEquals("rejected",repo.approve(master,16).text("status"))
        assertEquals(listOf("POST /api/sessions/table/events/16/approve","GET $updates"),calls)
        reply=Response(0)
        row=row.replace("rejected","accepted")
        assertEquals("accepted",repo.resolveApplication(master,16,null).text("status"))
        assertEquals(2,calls.count { it.startsWith("POST") })
        reply=Response(200,"""{"transfer":{"eventId":17,"status":"accepted"}}""")
        val accepted=row
        for (invalid in listOf("",accepted.replace("16","17"),accepted.replace("accepted","pending"),
                accepted.replace("item_transfer","money_transfer"),"$accepted,$accepted")) {
            row=invalid
            assertEquals(502,assertFailsWith<Problem>{repo.approve(master,16)}.status)
        }
        calls.clear()
        reply=Response(403)
        assertEquals(403,assertFailsWith<Problem>{repo.approve(master,16)}.status)
        assertEquals(1,calls.size)
    }

    @Test fun masterDecisionExcludesSnapshotsAndRequiresTheEncounterForNpc()=runTest {
        val npc=json("""{"kind":"npc","npcUid":"bird","encounterId":51,"name":"Ворон","hp":{"current":1},"snapshot":{"private":true}}""")
        assertNull(applicationTarget(json("""{"kind":"npc","npcUid":"bird"}""")))
        assertNull(applicationTarget(json("""{"kind":"character","charUuid":"../x"}""")))
        val calls=mutableListOf<JsonObject>()
        val network=Transport { path,_,body ->
            if (path.endsWith("checkAuth")) alice else {
                assertEquals("/api/sessions/table/events/16/application",path)
                calls+=json(requireNotNull(body))
                Response(200,"""{"transfer":{"eventId":16,"status":"accepted"}}""")
            }
        }
        val repo=login(network,Memory()).second.exchange
        assertFailsWith<IllegalArgumentException> { repo.resolveApplication(room,16,npc) }
        val master=room.copy(myRole="gm",myCharUuid=null)
        repo.resolveApplication(master,16,npc)
        assertEquals(setOf("npcUid","encounterId","kind"),calls.single()["target"].objectValue().keys)
        repo.resolveApplication(master,16,null)
        assertEquals("reject",calls.last().text("decision"))
        assertTrue(calls.last()["target"].objectValue().isEmpty())
    }
}
