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

    @Test fun reservedStackExplainsWhyBothMembershipActionsAreBlocked()=runTest {
        val calls=mutableListOf<String>()
        val replies=ArrayDeque(listOf(409,409,403,204,204))
        val repo=Sessions(Transport { path,method,_ ->
            calls+="$method $path"
            Response(replies.removeFirst())
        },null)
        val leave=assertFailsWith<Problem> { repo.leave(guest) }
        val kick=assertFailsWith<Problem> { repo.kick(master,18) }
        for (error in listOf(leave,kick)) {
            assertEquals(409,error.status)
            assertContains(error.explanation(),"передачу предметов")
        }
        val forbidden=assertFailsWith<Problem> { repo.kick(master,18) }
        assertEquals(403,forbidden.status)
        assertFalse(forbidden.explanation().contains("передачу"))
        repo.kick(master,18)
        repo.leave(guest)
        assertEquals(listOf("leave","participants/18","participants/18","participants/18","leave")
            .map { "DELETE /api/sessions/table/$it" },calls)
    }

    @Test fun positionBatchSurvivesRestartRejectsDivergenceAndDoesNotReplayACommittedMove()=runTest {
        val db=Memory()
        val boards=StoryBoards(db)
        val board=boards.board(master,StoryKind.Chapter,5)
        assertFailsWith<IllegalArgumentException>{boards.board(guest,StoryKind.Chapter,5)}
        val batch=BoardMove(listOf(BoardShift(1,BoardPoint(10f,0f),BoardPoint(25f,40f)),
            BoardShift(2,BoardPoint(60f,0f),BoardPoint(75f,40f))))
        val camera=BoardCamera(.7f,BoardPoint(12f,34f))
        board.saveCamera(camera)
        board.stage(batch)
        assertFailsWith<Problem> { boards.board(master,StoryKind.Chapter,5).stage(batch.copy(token="second")) }
        assertNull(boards.board(master,StoryKind.Scene,5).state().pending)
        assertNull(boards.board(master,StoryKind.Chapter,6).state().camera)
        var x=11
        var committed=false
        var writes=0
        var offline=false
        val api=Transport { path,method,raw ->
            if (offline) Response(0)
            else if (method=="PATCH") {
                assertTrue(path.endsWith("graph-nodes/positions"))
                val packet=Json.parseToJsonElement(requireNotNull(raw)).jsonObject
                assertEquals(2,packet.getValue("positions").jsonArray.size)
                val guard=packet.getValue("positions").jsonArray[1].jsonObject.getValue("expected").jsonObject
                assertEquals(JsonPrimitive(5),guard["parentId"])
                assertEquals(JsonPrimitive(60.0000000123),guard["x"])
                assertEquals(JsonPrimitive(0),guard["y"])
                writes++;committed=true;offline=true
                Response(0)
            } else Response(200,if (committed)
                """{"chapters":[{"id":1,"arcId":5,"positionX":25,"positionY":40},{"id":2,"arcId":5,"positionX":75,"positionY":40}]}"""
                else """{"chapters":[{"id":1,"arcId":5,"positionX":$x},{"id":2,"arcId":5,"positionX":60.0000000123}]}""")
        }
        val story=Story(api,master)
        assertEquals(409,assertFailsWith<Problem> { board.deliver(story,batch) }.status)
        assertEquals(0,writes)
        x=10
        assertEquals(0,assertFailsWith<Problem> { board.deliver(story,batch) }.status)
        val resumed=StoryBoards(db).board(master,StoryKind.Chapter,5)
        assertEquals(BoardState(camera,batch),resumed.state())
        offline=false
        assertEquals(BoardMatch.Applied,resumed.match(batch,resumed.deliver(story,batch)))
        assertNull(resumed.state().pending)
        assertEquals(1,writes)
        assertEquals(BoardMatch.Missing,board.match(batch,buildJsonObject {}))
    }

    @Test fun graphEdgesPreserveDirectionAndReconcileLostResponsesAtAllLevels()=runTest {
        for (kind in listOf(StoryKind.Chapter,StoryKind.Scene,StoryKind.Block)) {
            val (path,group,start,end)=kind.edgeFields()
            val board=StoryBoards(Memory()).board(master,kind,5)
            var edge:JsonObject?=null
            val writes=mutableListOf<String>()
            val api=Transport { endpoint,method,raw ->
                if (method=="GET") Response(200,buildJsonObject {
                    put(kind.endpoint,buildJsonArray {
                        for (id in 1..3) add(buildJsonObject { put("id",id);put(group,5) })
                    })
                    put("edges",JsonArray(listOfNotNull(edge)))
                }.toString()) else {
                    writes+="$method $endpoint"
                    if (method=="DELETE") edge=null else {
                        val packet=Json.parseToJsonElement(requireNotNull(raw)).jsonObject
                        assertEquals(JsonPrimitive(5),packet[group])
                        assertTrue(start in packet && end in packet)
                        edge=JsonObject(packet+("id" to JsonPrimitive(10)))
                    }
                    Response(0)
                }
            }
            val repo=Story(api,master)
            val added=StoryLink(null,1,2)
            board.link(repo,null,added)
            board.link(repo,null,added)
            val original=added.copy(id=10)
            val changed=original.copy(from=3,both=true,label="Мост")
            board.link(repo,original,changed)
            assertEquals(409,assertFailsWith<Problem> { board.link(repo,original,null) }.status)
            board.link(repo,changed,null)
            assertEquals(listOf("POST /api/sessions/table/$path","PATCH /api/sessions/table/$path/10",
                "DELETE /api/sessions/table/$path/10"),writes)
        }
    }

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
            put("mode","idle"); put("visible",false); put("revision",0); put("material",buildJsonObject { put("note","secret") })
        })
        repo.story(master).move(StoryKind.Block,8,BoardMove(listOf(BoardShift(3,BoardPoint(0f,0f),BoardPoint(10f,24f)))),
            Json.parseToJsonElement("""{"items":[{"id":3}]}""").jsonObject)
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

    @Test fun playerReturnSurvivesRestartWithoutStoringThePrivateSheet() = runTest {
        val db=Memory()
        val player=Json.parseToJsonElement("""{"charUuid":"runner","charId":18,"version":3,"canOpenSheet":true,"data":{"note":"private"}}""").jsonObject
        val scene=Json.parseToJsonElement("""{"active":true,"round":2,"turnIndex":0,"combatants":[
            {"type":"player","position":"dead","defeatedOnScene":true,"uid":"p","charId":18,"initiative":15},
            {"type":"npc","uid":"wolf","position":"combat","initiative":11,"hpCurrent":5}]}""").jsonObject
        val before=EncounterSnapshot(scene,2)
        val returned=before.board.returnPlayer("p",player)
        val packets=mutableListOf<String>()
        val api=Transport { path,method,raw ->
            when {
                path.endsWith("checkAuth")->alice
                method=="POST" -> {
                    assertEquals("/api/sessions/table/encounter/revive",path)
                    val body=WireJson.parseToJsonElement(requireNotNull(raw)).jsonObject
                    assertEquals(1,body["turnIndex"].number())
                    assertEquals(3,body["characterVersion"].number())
                    assertFalse(db.rows.getValue("account:7:encounter:table").contains("private"))
                    packets+=raw
                    if(packets.size==1) Response(0) else Response(200,buildJsonObject {
                        put("clientActionId",body.text("clientActionId"));put("version",3);put("characterVersion",4)
                    }.toString())
                }
                else->Response(200,WireJson.encodeToString(EncounterSnapshot(returned.data,3)))
            }
        }
        val (client,space)=login(api,db)
        assertFailsWith<Problem>{ space.encounters.revive(master,before,player,"p",4) }
        assertFailsWith<Problem>{ client.account.logout() }
        val repo=login(api,db).second.encounters
        assertTrue(requireNotNull(repo.pending(master)).waitingForRevival)
        assertFailsWith<IllegalArgumentException>{ repo.retry(guest) }
        assertEquals("wolf",repo.retry(master).board.current)
        assertEquals(2,packets.size)
        assertEquals(packets.first(),packets.last())
        assertNull(repo.pending(master))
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

    @Test fun chatHistoryConfirmsOnlyTheExactPendingMessage() = runTest {
        val db=Memory()
        val player=guest.copy(myCharUuid="hero")
        var posts=0
        val (client,workspace)=login(Transport { path,method,_ ->
            when {
                path.endsWith("checkAuth") -> alice
                path=="/api/char/hero/interactions" && method=="POST" -> { posts++;Response(0) }
                else -> error("unexpected endpoint")
            }
        },db)
        val repo=workspace.exchange
        suspend fun lose():PendingExchange {
            assertFailsWith<Problem> { repo.message(player,"other","  Привет  ") }
            return requireNotNull(repo.pending(player))
        }
        val command=lose()
        suspend fun history(token:String=command.body.text("clientActionId"),from:String="hero",to:String="other",
                            message:String="Привет",kind:String="chat_message")=ChatWindow(from,to).refresh {
            buildJsonObject { putJsonArray("events") { addJsonObject {
                put("id",10);put("clientActionId",token);put("type",kind)
                putJsonObject("data") { put("senderCharUuid",from);put("recipientCharUuid",to);put("message",message) }
            } } }
        }
        val saved=history()
        for (wrong in listOf(history(""),history("different"),history(from="other",to="hero"),
            history(to="another"),history(message="Привет!"),history(kind="rps_challenge"))) {
            assertFalse(repo.confirmMessage(player,command,wrong))
        }
        assertFalse(command.deliveredIn(player.copy(session=player.session.copy(uuid="another")),saved))
        assertFalse(command.deliveredIn(player.copy(myCharUuid="another"),saved))
        assertFalse(command.deliveredIn(master,saved))
        assertEquals(command,repo.pending(player))
        assertTrue(repo.confirmMessage(player,command,saved))
        assertNull(repo.pending(player))
        assertTrue(client.account.pendingTableCommands().isEmpty())
        assertFalse(db.rows.values.any { it.contains("Привет") })
        val second=lose()
        assertFalse(repo.confirmMessage(player,command,saved))
        assertFalse(repo.confirmMessage(player,second,saved))
        assertEquals(second,repo.pending(player))
        assertEquals(2,posts)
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
