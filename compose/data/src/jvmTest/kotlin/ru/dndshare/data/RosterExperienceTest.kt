package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class RosterExperienceTest {
    private val db = Memory()
    private val master = SessionView(Campaign("table","Порт","active",systemName="DND5e"),"gm")
    private val calls = mutableListOf<Pair<String,String>>()
    private var lost = true
    private var current = master.copy(participants=listOf(player("a",10),player("b",19)))
    private fun player(id:String,points:Int,red:Boolean=false)=buildJsonObject {
        put("charUuid",id);put("version",2);put("canOpenSheet",true)
        put("data",buildJsonObject {
            put("private","not-for-storage")
            put("values",buildJsonObject {
                put(if(red) "progression" else "lvl",buildJsonObject { put(if(red) "ipAvailable" else "exp",points) })
            })
        })
    }
    private val api=Transport { path,method,raw ->
        when {
            path.endsWith("checkAuth") -> alice
            path.endsWith("/sessions/table") -> Response(200,WireJson.encodeToString(current))
            method=="PATCH" -> {
                calls += path to requireNotNull(raw)
                val packet=Json.parseToJsonElement(raw).jsonObject
                if (lost && path.endsWith("/b/data")) Response(0) else
                    Response(200,WireJson.encodeToString(SheetChange(2,3,packet.text("mutationId"))))
            }
            else -> fail(path)
        }
    }

    @Test fun lostResponseRetainsOnlyUnconfirmedActorsAndTheirOriginalPacket() = runTest {
        val (client,space)=login(api,db)
        val batch=space.experience.award(master,setOf("a","b"),42)
        assertEquals(2,batch.total)
        assertEquals("b",batch.remaining.single().actor)
        assertFalse(db.rows.values.any { "not-for-storage" in it })
        assertEquals(setOf(batch.id),client.account.pendingTableCommands())
        assertFailsWith<Problem> { client.account.logout() }
        val again=login(api,db).second.experience
        current=current.copy(participants=listOf(player("a",52),player("b",61)))
        lost=false
        val confirmed=again.retry(master,assertNotNull(again.pending(master)))
        assertTrue(confirmed.remaining.isEmpty())
        assertNull(again.pending(master))
        assertEquals(listOf("/api/char/a/data","/api/char/b/data","/api/char/b/data"),calls.map { it.first })
        assertEquals(calls[1],calls[2])
        val patch=Json.parseToJsonElement(calls.last().second).jsonObject["patches"].arrayValue().single().jsonObject
        assertEquals(sheetPath("values","lvl","exp"),patch["path"].arrayValue())
        assertEquals(61,patch["value"].number())
        assertFailsWith<Problem> { again.retry(master,batch) }
    }

    @Test fun membershipLossPreventsRetryAndUnsupportedTargetsNeverWrite() = runTest {
        val repo=login(api,db).second.experience
        assertFailsWith<IllegalArgumentException> { repo.award(master.copy(myRole="player"),setOf("a"),1) }
        assertFailsWith<Problem> { repo.award(master,setOf("a","other"),1) }
        assertTrue(calls.isEmpty())
        val batch=repo.award(master,setOf("b"),1)
        current=current.copy(participants=listOf(player("a",10)))
        assertEquals(batch,repo.retry(master,batch))
        current=current.copy(myRole="player")
        assertFailsWith<Problem> { repo.retry(master,batch) }
        assertEquals(1,calls.size)
        repo.stop(master,batch)
        assertNull(repo.pending(master))
    }

    @Test fun redAwardsOnlyChangeAvailableIP() = runTest {
        current=master.copy(session=master.session.copy(systemName="Cyberpunk"),participants=listOf(player("a",80,true)))
        val repo=login(api,db).second.experience
        assertFailsWith<Problem> { repo.award(current,setOf("a"),100_000_000) }
        repo.award(current,setOf("a"),20)
        val packet=Json.parseToJsonElement(calls.single().second).jsonObject
        val patch=packet["patches"].arrayValue().single().jsonObject
        assertEquals(sheetPath("values","progression","ipAvailable"),patch["path"].arrayValue())
        assertEquals(100,patch["value"].number())
    }
}
