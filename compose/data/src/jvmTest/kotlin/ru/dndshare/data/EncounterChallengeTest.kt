package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*

class EncounterChallengeTest {
    private val master = SessionView(Campaign("table","Порт","active"), "gm")
    private val db = Memory()
    private var current = EncounterSnapshot(Json.parseToJsonElement("""
        {"active":true,"turnIndex":0,"round":2,"combatants":[
            {"type":"npc","uid":"wolf","position":"combat","hpCurrent":8,"override":{"hp":10}},
            {"type":"npc","uid":"bat","position":"reserve","hpCurrent":6},
            {"type":"npc","uid":"ghost","position":"dead","hpCurrent":0}]}
    """).jsonObject, 3)
    private val dice = mutableListOf<JsonObject>()
    private val events = mutableMapOf<String,JsonObject>()
    private var dropEvent = false
    private var reject = ""
    private var dropPatch = false
    private val receipts = mutableMapOf<String,Response>()
    private val api = Transport { path, method, raw ->
        val body = raw?.let { WireJson.parseToJsonElement(it).jsonObject } ?: buildJsonObject {}
        when {
            path.endsWith("checkAuth") -> alice
            path.endsWith("/d20") -> {
                dice += body
                if (body.text("npcUid")==reject) Response(404)
                else Response(200, if ("previous" in body) """{"rolls":[19]}""" else
                    """{"rolls":[7],"karmic":true,"balanceBefore":1,"balanceAfter":2}""")
            }
            path.endsWith("/events") -> {
                val id = body.text("clientActionId")
                val event = events.getOrPut(id) { JsonObject(body + ("id" to JsonPrimitive(events.size + 1))) }
                assertEquals(JsonObject(event - "id"), body)
                if (dropEvent) { dropEvent = false; Response(0) }
                else Response(201,buildJsonObject { put("event",event) }.toString())
            }
            path.endsWith("/encounter") && method == "PATCH" -> {
                val id = body.text("mutationId")
                val receipt = receipts.getOrPut(id) {
                    assertEquals(current.version,body["baseVersion"].referenceId())
                    val patches = WireJson.decodeFromJsonElement<List<SheetPatch>>(body.getValue("patches"))
                    current = EncounterSnapshot(applySheetPatches(current.data,patches),current.version+1)
                    Response(200,WireJson.encodeToString(SheetChange(current.version-1,current.version,id,patches)))
                }
                if (dropPatch) { dropPatch=false; Response(0) } else receipt
            }
            path.endsWith("/encounter") -> Response(200,WireJson.encodeToString(current))
            else -> fail(path)
        }
    }
    private fun roll(uid:String) = ChallengeRoll(ChallengeActor(uid,uid), PreparedD20Roll(
        SheetRollRequest("Ловкость", "saving_throw", 2, bonus=2), "normal",2,listOf(3),3,
        rollDice("1d4") { 3 }.parts))

    @Test fun lostEventAndLostBoardReceiptResumeWithoutDuplicatingRolls() = runTest {
        val (client,space)=login(api,db)
        dropEvent=true
        assertEquals(0,assertFailsWith<Problem> {
            space.challenges.start(master,current,"DEX",true,listOf(roll("wolf"),roll("bat")))
        }.status)
        val pending=assertNotNull(space.challenges.pending(master))
        assertEquals(1,pending.results.size)
        assertEquals(setOf(pending.id),client.account.pendingTableCommands())
        assertFailsWith<Problem> { client.account.logout() }
        assertFailsWith<Problem> { space.encounters.apply(master,current,current.board.adjustHp("wolf",-1)) }
        val again=login(api,db).second.challenges
        dropPatch=true
        assertFailsWith<Problem> { again.retry(master,pending) }
        val final=again.retry(master,assertNotNull(again.pending(master)))
        assertNull(again.pending(master))
        assertEquals(3,dice.size)
        assertEquals(2,dice.map { it.text("requestId") }.distinct().size)
        assertEquals(2,events.size)
        assertEquals(1,receipts.size)
        val board=final.snapshot.board
        assertEquals(2,board.round)
        assertEquals(12,board.challenge?.get("results").objectValue()["wolf"].objectValue()["total"].number())
        assertEquals(2,events.values.first()["data"].objectValue()["result"].objectValue()["karmicDice"].objectValue()["after"].number())
        val extra=extraChallengeRoll(ChallengeActor("wolf","Волк"),requireNotNull(board.challenge),2,"Дополнительный","advantage")
        val next=again.start(master,current,"DEX",true,listOf(extra)).snapshot.board
        val results=next.challenge?.get("results").objectValue()
        assertEquals(7,dice.last()["previous"].number())
        assertEquals(24,results["wolf"].objectValue()["total"].number())
        assertEquals(12,results["bat"].objectValue()["total"].number())
        assertEquals(listOf(0),results["wolf"].objectValue()["dropped"].arrayValue().map { it.number() })
        assertEquals(next.clearChallenge().data,applySheetPatches(next.data,next.clearChallenge().patches(next.data)))
    }

    @Test fun missingTargetKeepsSuccessfulResultsAndPlayersCannotStart() = runTest {
        val repo = login(api,db).second.challenges
        assertFailsWith<IllegalArgumentException> { repo.start(master.copy(myRole="player"),current,"DEX",true,listOf(roll("wolf"))) }
        assertFailsWith<IllegalArgumentException> { repo.start(master,current,"DEX",true,listOf(roll("ghost"))) }
        assertTrue(dice.isEmpty())
        reject="bat"
        val receipt=repo.start(master,current,"DEX",true,listOf(roll("wolf"),roll("bat")))
        assertEquals(setOf("bat"),receipt.rejected)
        assertEquals(setOf("wolf"),receipt.snapshot.board.challenge?.get("results").objectValue().keys)
    }

    @Test fun redCriticalAndFumbleUseOneExtraD10AndNoD20() = runTest {
        val repo=login(api,db).second.challenges
        fun red(uid:String,first:Int):ChallengeRoll {
            val rolls=listOf(first,6).iterator()
            return redChallengeRoll(ChallengeActor(uid,uid),"Рефлексы",8) { rolls.next() }
        }
        val table=master.copy(session=master.session.copy(systemName="Cyberpunk"))
        val result=repo.start(table,current,"REF",false,listOf(red("wolf",10),red("bat",1))).snapshot.board
        val scores=result.challenge?.get("results").objectValue()
        assertEquals(24,scores["wolf"].objectValue()["total"].number())
        assertEquals(3,scores["bat"].objectValue()["total"].number())
        assertTrue(dice.isEmpty())
        assertEquals(2,events.size)
    }
}
