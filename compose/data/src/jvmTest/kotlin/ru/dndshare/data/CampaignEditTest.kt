package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*

class CampaignEditTest {
    private val master = SessionView(Campaign("table","Маяк","active"), "gm")
    private val guest = master.copy(myRole = "player")
    private val roster = listOf(buildJsonObject { put("charId", 18); put("charUuid","runner") })

    @Test fun ownershipAndPrivateFields() = runTest {
        val calls = mutableListOf<String>()
        val api = Transport { path, method, raw ->
            calls += "$method $path"
            if (path.endsWith("presentation")) {
                assertFalse(raw.orEmpty().contains("secret"))
                Response(200, "{}")
            } else Response(204)
        }
        val repo = Sessions(api,null)
        assertFailsWith<IllegalArgumentException> { repo.story(guest) }
        assertFailsWith<IllegalArgumentException> { repo.setting(guest, "players.openSheets",true) }
        assertFailsWith<IllegalArgumentException> { repo.kick(guest, 18) }
        assertFailsWith<IllegalArgumentException> { repo.leave(master) }
        assertTrue(calls.isEmpty())
        repo.present(master, buildJsonObject {
            put("mode","idle"); put("visible",false); put("material",buildJsonObject { put("note","secret") })
        })
        repo.story(master).move(StoryKind.Block,mapOf(3L to (10f to 24f)))
        repo.adjustTimer("table","1",-60)
        assertEquals(listOf("PUT /api/sessions/table/presentation","PATCH /api/sessions/table/graph-nodes/positions",
            "PATCH /api/sessions/table/timers/1/subtract"),calls)
    }

    @Test fun worldAndGraphChangesRetainUneditedValues() {
        val previous = Json.parseToJsonElement("""{"name":"А","id":9,"role":"NPC","raceItemId":1,
            "relations":[{"id":2,"note":"Подсказка","type":"location","name":"Порт"}],"scenarioUsages":[1]}""").jsonObject
        val updated = storyPayload(StoryKind.Npc,previous,buildJsonObject { put("name","В") })
        assertEquals(setOf("name","role","raceItemId","relations"), updated.keys)
        assertEquals("В",updated.text("name"))
        assertEquals("Подсказка",updated.getValue("relations").jsonArray.single().jsonObject.text("note"))
        assertFalse("name" in updated.getValue("relations").jsonArray.single().jsonObject)
        val block = Json.parseToJsonElement("""{"type":"list","data":{"rows":[{"text":"А"}]},"title":"Начало"}""").jsonObject
        assertEquals(JsonPrimitive(false),storyPayload(StoryKind.Block,block,block)["dataChanged"])
    }

    @Test fun lostResponseReusesEncounterCommandAndReadsServerProjection() = runTest {
        val db = Memory()
        var version = 0L
        var doc = Json.parseToJsonElement("""{"active":false,"turnIndex":0,"round":0,"combatants":[]}""").jsonObject
        val packets = mutableListOf<String>()
        val api = Transport { path, method, raw ->
            when {
                path.endsWith("checkAuth") -> alice
                method == "PATCH" -> {
                    val packet = WireJson.parseToJsonElement(requireNotNull(raw)).jsonObject
                    packets.add(raw)
                    assertNotNull(db.rows["account:7:encounter:table"])
                    if (packets.size == 1) {
                        doc = applySheetPatches(doc,WireJson.decodeFromJsonElement<List<SheetPatch>>(packet.getValue("patches")))
                        version++
                        Response(0)
                    } else Response(200,buildJsonObject {
                        put("fromVersion",0); put("version",1); put("mutationId",packet.text("mutationId"))
                    }.toString())
                }
                else -> Response(200,WireJson.encodeToString(EncounterSnapshot(doc,version)))
            }
        }
        val (client,space) = login(api,db)
        val initial = space.encounters.load(master)
        val board = initial.board.reconcile(roster).move(setOf("p-18"),"combat") { 9 }
        assertFailsWith<Problem> { space.encounters.apply(master,initial,board) }
        assertFailsWith<Problem> { client.account.logout() }
        val restored = login(api,db).second.encounters
        assertFailsWith<IllegalArgumentException> { restored.retry(guest) }
        assertNotNull(restored.pending(master))
        assertEquals(1,restored.retry(master).version)
        assertEquals(packets.first(),packets.last())
        assertNull(restored.pending(master))
    }

    @Test fun npcSaveRetainsServerIdAndNeverOverwritesANewerScene() = runTest {
        val db = Memory()
        val row = Json.parseToJsonElement("""{"uid":"wolf","type":"npc","effectInstances":[{"uid":"ice","effect_id":4}]}""").jsonObject
        val before = row.getValue("effectInstances").jsonArray
        val action = NpcEffectSave(ChallengeActor("wolf","Волк"),row,
            PreparedD20Roll(SheetRollRequest("Холод","saving_throw"),"advantage",3,emptyList(),0,emptyList()),
            StatusSaveOutcomes(18,before,JsonArray(emptyList()),before))
        var scene = EncounterSnapshot(buildJsonObject { put("combatants",JsonArray(listOf(row))) },5)
        val rolls = mutableListOf<String>()
        val events = mutableListOf<JsonObject>()
        var patches = 0
        val api = Transport { path,method,raw ->
            when {
                path.endsWith("checkAuth") -> alice
                path.endsWith("/d20") -> {
                    rolls += requireNotNull(raw)
                    if (rolls.size != 2) Response(0) else Response(200,"""{"rolls":[2,15],"karmic":true,"balanceBefore":0,"balanceAfter":-1}""")
                }
                method=="PATCH" -> {
                    patches++
                    val body = Json.parseToJsonElement(requireNotNull(raw)).jsonObject
                    val changes = WireJson.decodeFromJsonElement<List<SheetPatch>>(body.getValue("patches"))
                    scene = EncounterSnapshot(applySheetPatches(scene.data,changes),6)
                    Response(200,WireJson.encodeToString(SheetChange(5,6,body.text("mutationId"),changes)))
                }
                path.endsWith("/events") -> {
                    val body = Json.parseToJsonElement(requireNotNull(raw)).jsonObject
                    events += body
                    Response(201,buildJsonObject { put("event",JsonObject(body + ("id" to JsonPrimitive(6)))) }.toString())
                }
                else -> Response(200,WireJson.encodeToString(scene))
            }
        }
        val repo = login(api,db).second.encounters
        assertFailsWith<IllegalArgumentException> { repo.effectSave(guest,scene,action) {} }
        assertFailsWith<Problem> { repo.effectSave(master,scene,action) {} }
        assertTrue(assertNotNull(repo.pending(master)).waitingForSave)
        assertEquals(0,patches)
        val resumed = login(api,db).second.encounters
        val after = resumed.retry(master)
        assertEquals(rolls.first(),rolls.last())
        assertEquals(2,rolls.size)
        assertEquals(Json.parseToJsonElement(rolls.first()).jsonObject.text("requestId"),events.single().text("clientActionId"))
        assertTrue(after.board.rows.single()["effectInstances"].arrayValue().isEmpty())
        assertNull(resumed.pending(master))
        scene = scene.copy(version=7,data=buildJsonObject { put("combatants",JsonArray(listOf(row))) })
        assertFailsWith<Problem> { resumed.effectSave(master,scene,action) {} }
        scene = scene.copy(version=8)
        assertEquals(409,assertFailsWith<Problem> { resumed.retry(master) }.status)
        assertEquals(3,rolls.size)
        assertEquals(1,patches)
        assertEquals(1,events.size)
        assertNull(resumed.pending(master))
    }

    @Test fun initiativeRetriesOnlyUnconfirmedEventsAfterBoardCommit() = runTest {
        val db=Memory()
        var doc=EncounterSnapshot(buildJsonObject { put("combatants",JsonArray(emptyList())) },1)
        val writes=mutableListOf<String>()
        val log=mutableListOf<JsonObject>()
        val api=Transport { path,method,raw ->
            when {
                path.endsWith("checkAuth") -> alice
                method=="PATCH" -> {
                    writes += requireNotNull(raw)
                    val body=Json.parseToJsonElement(raw).jsonObject
                    assertFalse("metadata" in body)
                    val patches=WireJson.decodeFromJsonElement<List<SheetPatch>>(body.getValue("patches"))
                    doc=EncounterSnapshot(applySheetPatches(doc.data,patches),2)
                    Response(200,WireJson.encodeToString(SheetChange(1,2,body.text("mutationId"),patches)))
                }
                method=="POST" && path.endsWith("/events") -> {
                    val body=Json.parseToJsonElement(requireNotNull(raw)).jsonObject
                    log += body
                    if (log.size==2) Response(0) else Response(201,buildJsonObject {
                        put("event",JsonObject(body + ("id" to JsonPrimitive(7))))
                    }.toString())
                }
                else -> Response(200,WireJson.encodeToString(doc))
            }
        }
        val desk=login(api,db).second.encounters
        val next=doc.board.add(null,"Волк",7,"enemy",2)
        val events=next.rows.map { row -> buildJsonObject {
            put("type","dice_roll"); put("clientActionId",row.text("uid"))
            put("data",buildJsonObject { put("kind","initiative") })
        } }
        assertFailsWith<Problem> { desk.apply(master,doc,next,events) }
        val waiting=assertNotNull(desk.pending(master))
        assertTrue(waiting.patches.isEmpty())
        assertEquals(listOf(events.last()),waiting.metadata)
        val reopened=login(api,db).second.encounters
        assertEquals(doc,reopened.retry(master))
        assertEquals(1,writes.size)
        assertEquals(events + events.last(),log)
        assertNull(reopened.pending(master))
    }

    @Test fun turnsDamageAndStoppingPreserveUnrelatedState() {
        val seed = EncounterBoard(Json.parseToJsonElement(
            """{"active":false,"turnIndex":0,"round":0,"combatants":[],"reserveTabs":[{"id":"test"}]}""").jsonObject)
        val board = seed.reconcile(roster).add(null,"Страж",12,"enemy",1)
        val npc = board.rows.last().text("uid")
        val prepared = board.move(setOf(npc,"p-18"),"combat") { 0 }
            .change(npc) { JsonObject(it + ("hpTemp" to JsonPrimitive(3))) }
        val live = prepared.toggle { if (it.text("uid") == npc) 17 else 9 }
        assertEquals(npc, live.current)
        assertEquals("p-18",live.advance(false).current)
        assertEquals(2,live.advance(false).advance(false).round)
        val damaged = live.adjustHp(npc,-5)
        assertEquals(10,damaged.rows.last()["hpCurrent"].number())
        assertEquals(0,damaged.rows.last()["hpTemp"].number())
        assertEquals("p-18",damaged.adjustHp(npc,-10).current)
        val finished = damaged.toggle { error("must not reroll") }
        assertEquals(0, finished.round)
        assertFalse(finished.active)
        assertEquals(seed.data["reserveTabs"],finished.data["reserveTabs"])
    }

    @Test fun failedMessageResumesOnlyForOriginalActorAndReusesActionId() = runTest {
        val db = Memory()
        val player = guest.copy(myCharUuid = "hero")
        val delivered = mutableListOf<String>()
        val network = Transport { path, _, raw ->
            when {
                path.endsWith("checkAuth") -> alice
                path == "/api/char/hero/interactions" -> {
                    delivered.add(requireNotNull(raw))
                    if (delivered.size == 1) Response(0) else Response(201,"{}")
                }
                else -> error("unexpected endpoint")
            }
        }
        val (client,workspace) = login(network,db)
        val repo = workspace.exchange
        assertFailsWith<Problem> { repo.message(player,"other","Привет") }
        val guard = client.account.pendingTableCommands()
        assertEquals(1,guard.size)
        assertEquals(409,assertFailsWith<Problem> { client.account.logout() }.status)
        assertEquals(409,assertFailsWith<Problem> { client.account.logout(setOf("wrong-request")) }.status)
        val again = login(network,db).second.exchange
        val pending = requireNotNull(again.pending(player))
        assertNull(again.pending(player.copy(myCharUuid = "other")))
        assertNull(again.pending(master))
        assertFailsWith<Problem> { again.message(player,"other","Второе сообщение") }
        again.retry(player,pending)
        assertEquals(2,delivered.size)
        assertEquals(delivered.first(),delivered.last())
        assertNull(again.pending(player))
        assertTrue(client.account.pendingTableCommands().isEmpty())
        assertFalse(db.rows.values.any { it.contains("Привет") })
    }

    @Test fun bulkStoryActionsUseStableIdsAndRequireValidLevels() = runTest {
        val calls = mutableListOf<String>()
        val service = Story(Transport { path,method,text ->
            calls += "$method $path " + requireNotNull(text)
            Response(204)
        },master)
        assertFailsWith<IllegalArgumentException> { service.updateStatus(StoryKind.Block,setOf(2L),"ready") }
        assertFailsWith<IllegalArgumentException> { service.removeNodes(StoryKind.Scene,emptySet()) }
        assertFailsWith<IllegalArgumentException> { service.removeNodes(StoryKind.Arc,setOf(12L)) }
        assertFailsWith<IllegalArgumentException> { service.removeNodes(StoryKind.Scene,(1L..201L).toSet()) }
        assertFailsWith<IllegalArgumentException> { service.updateStatus(StoryKind.Chapter,setOf(1L),"undefined") }
        assertTrue(calls.isEmpty())
        service.updateStatus(StoryKind.Chapter,setOf(7,3),"ready")
        service.removeNodes(StoryKind.Block,setOf(16))
        assertEquals("""PATCH /api/sessions/table/graph-nodes/status {"level":"chapters","ids":[3,7],"status":"ready"}""",calls[0])
        assertEquals("""POST /api/sessions/table/graph-nodes/delete {"level":"blocks","ids":[16]}""",calls[1])
    }
}
