package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*

class EncounterImpactTest {
    private val master = SessionView(Campaign("table","Порт","active"), "gm")
    private val guest = master.copy(myRole = "player")
    private val db = Memory()
    private val actors = Json.parseToJsonElement("""[
        {"type":"player","uid":"p-1","charUuid":"hero","position":"combat"},
        {"type":"npc","uid":"wolf","position":"reserve","hpCurrent":13,"override":{"hp":13}}
    ]""").jsonArray.map { it.jsonObject }
    private val snapshot = EncounterSnapshot(buildJsonObject { put("combatants",JsonArray(actors)) }, 2)
    private val targets = Json.parseToJsonElement("""[
        {"kind":"npc","npcUid":"wolf","encounterId":42,"hp":{"current":13},"snapshot":{"private":"hidden"}},
        {"kind":"character","charUuid":"hero","name":"Лина","hp":{"current":20}}
    ]""").jsonArray.map { it.jsonObject }
    private val bodies = mutableListOf<String>()
    private var postStatus = 200
    private var loadStatus = 200
    private var incomplete = false
    private val api = Transport { path, _, raw ->
        when {
            path.endsWith("checkAuth") -> alice
            path.endsWith("/save-targets") -> Response(200,buildJsonObject { put("targets",JsonArray(targets)) }.toString())
            path.endsWith("/impacts") -> {
                bodies += requireNotNull(raw)
                val body = Json.parseToJsonElement(raw).jsonObject
                val result = body["targets"].arrayValue().map {
                    val target = it.jsonObject["target"].objectValue()
                    buildJsonObject {
                        put("target",target); put("key",sequenceTargetKey(target))
                        put("before",buildJsonObject { put("current",13) })
                        put("after",buildJsonObject { put("current",9) })
                    }
                }
                Response(postStatus,buildJsonObject {
                    put("event",buildJsonObject {
                        put("id",123); put("type","damage_applied"); put("clientActionId",body.text("clientActionId"))
                        put("data",buildJsonObject { put("impacts",JsonArray(if (incomplete) result.drop(1) else result)) })
                    })
                }.toString())
            }
            path.endsWith("/encounter") -> Response(loadStatus,WireJson.encodeToString(snapshot))
            else -> fail(path)
        }
    }

    @Test fun frozenTargetsAndLostReceiptSurviveRestart() = runTest {
        val (client,space)=login(api,db)
        val rows=space.impacts.targets(master,actors)
        assertEquals("hero",rows.first().text("charUuid"))
        postStatus=0
        assertEquals(0,assertFailsWith<Problem> { space.impacts.damage(master,rows,4) }.status)
        val pending=assertNotNull(space.impacts.pending(master))
        assertEquals(setOf(pending.id),client.account.pendingTableCommands())
        assertFalse("hidden" in db.rows.values.joinToString())
        assertFailsWith<Problem> { client.account.logout() }
        assertFailsWith<Problem> { space.encounters.apply(master,snapshot,snapshot.board.adjustHp("wolf",-1)) }
        val again=login(api,db).second.impacts
        assertFailsWith<IllegalArgumentException> { again.retry(guest,pending) }
        postStatus=200
        val receipt=again.retry(master,pending)
        assertTrue(receipt.replayed)
        assertEquals(2,receipt.results.size)
        assertEquals(2,bodies.size)
        assertEquals(bodies.first(),bodies.last())
        assertNull(again.pending(master))
        assertFailsWith<Problem> { again.retry(master,pending) }
    }

    @Test fun immediateReceiptIsNotHistorical() = runTest {
        val repo = login(api,db).second.impacts
        val receipt=repo.damage(master,targets,4)
        assertFalse(receipt.replayed)
        assertEquals(2,receipt.results.size)
        assertNull(repo.pending(master))
    }

    @Test fun confirmedDamageCanRefreshWithoutAnotherPost() = runTest {
        val repo = login(api,db).second.impacts
        loadStatus=0
        assertFailsWith<Problem> { repo.damage(master,targets,4) }
        val saved=assertNotNull(repo.pending(master))
        assertTrue(saved.committed)
        loadStatus=200
        val refreshed=repo.retry(master,saved)
        assertTrue(refreshed.replayed)
        assertTrue(refreshed.results.isEmpty())
        assertEquals(snapshot,refreshed.snapshot)
        assertEquals(1,bodies.size)
        assertNull(repo.pending(master))
    }

    @Test fun rejectInvalidOrPartialReplies() = runTest {
        val repo = login(api,db).second.impacts
        assertFailsWith<IllegalArgumentException> { repo.damage(guest,targets,1) }
        assertFailsWith<IllegalArgumentException> { repo.damage(master,targets,100001) }
        assertFailsWith<IllegalArgumentException> { repo.damage(master,targets+targets,1) }
        assertFailsWith<Problem> { repo.targets(master,listOf(JsonObject(actors.last()+("uid" to JsonPrimitive("lost"))))) }
        assertTrue(bodies.isEmpty())
        incomplete=true
        assertEquals(502,assertFailsWith<Problem> { repo.damage(master,targets,1) }.status)
        val command=assertNotNull(repo.pending(master))
        assertFalse(command.committed)
        postStatus=409
        assertEquals(409,assertFailsWith<Problem> { repo.retry(master,command) }.status)
        assertNull(repo.pending(master))
    }
}
