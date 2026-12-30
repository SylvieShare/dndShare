package ru.dndshare.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class PriorAccessTest {
    private val session="/api/sessions/room"
    private val history="/api/char/other/history?before=1"
    private val allowed=Response(200,"""{"session":{"uuid":"room"},"myRole":"gm"}""")
    private val denied=Response(200,"""{"session":{"uuid":"room"},"myRole":"player"}""")
    private val writable=Response(200,"""{"changes":[]}""")
    private val entries=listOf("7:session-map:room:m","7:global-map:room:w","encounter:7:room","character-command:7:other")
        .mapIndexed { index,id ->
            val base=buildJsonObject {
                put("name","secret")
                if(index==0) { put("document",buildJsonObject {});put("state",buildJsonObject {}) }
                if(index==1) put("routes",JsonArray(emptyList()))
            }
            val change=SheetPatch(path=sheetPath("name"),value=JsonPrimitive("private edit"))
            val queue=PriorQueue(base,3,listOf(PriorGroup(listOf(change))))
            PriorRecord(priorPrefix+id,WireJson.encodeToString(queue),index.toString().repeat(64))
        }

    private class Vue(var entries:List<PriorRecord>):PriorMigrationSource {
        override suspend fun read(account:Long)=entries
        override suspend fun wizard(owner:Long?,kind:PriorWizardKind):PriorRecord?=null
        override suspend fun confirmedWizard(owner:Long,kind:PriorWizardKind):PriorRecord?=null
    }

    private fun snapshot(index:Int):Response {
        val base=WireJson.decodeFromString<PriorQueue>(entries[index].value).base
        return when(index) {
            0,1 -> Response(200,buildJsonObject {
                putJsonArray("maps") {
                    addJsonObject {
                        put("id",if(index==0) "m" else "w")
                        put("revision",3)
                        base.forEach { (k,v)->put(k,v) }
                    }
                }
            }.toString())
            2 -> Response(200,WireJson.encodeToString(EncounterSnapshot(base,3)))
            else -> Response(200,WireJson.encodeToString(CharacterSheet("DND5",42,base,3,publicVisible=true)))
        }
    }

    @Test fun listRechecksEachScopeWithoutDisclosingIdentifiersOrContents()=runTest {
        val reads=mutableListOf<String>()
        var role=allowed
        var command=writable
        val service=Recovery(Vue(entries),7,Transport { path,method,_ ->
            assertEquals("GET",method)
            reads.add(path)
            when(path) { session -> role; history -> command; else -> error(path) }
        },Memory())
        assertTrue(service.list().all { it.available })
        assertEquals(listOf(session,history),reads)
        for (error in listOf(denied,Response(403),Response(404),Response(0),Response(200,"{}"),
            Response(200,"""{"session":{"uuid":"wrong"},"myRole":"gm"}"""))) {
            role=error
            command=error
            val rows=service.list()
            assertEquals(4,rows.size)
            for(item in rows){
                assertFalse(item.available)
                assertEquals(priorAccessMessage,item.reason)
                assertTrue(item.id.isEmpty() && item.key.isEmpty() && item.fields.isEmpty() && item.original.isEmpty())
            }
        }
        assertEquals(14,reads.size)
        val cancelled=Recovery(Vue(entries),7,Transport { _,_,_ -> throw CancellationException() },Memory())
        assertFailsWith<CancellationException> { cancelled.list() }
    }

    @Test fun roleLossDuringSnapshotBlocksEveryKindIncludingPublicCharacters()=runTest {
        entries.forEachIndexed { index,row ->
            var revoked=false
            val db=Memory()
            val service=Recovery(Vue(listOf(row)),7,Transport { path,method,_ ->
                assertEquals("GET",method)
                when(path) {
                    session -> if(revoked) denied else allowed
                    history -> if(revoked) Response(403) else writable
                    else -> { revoked=true;snapshot(index) }
                }
            },db)
            val item=service.list().single()
            assertTrue(item.available)
            assertEquals(403,assertFailsWith<Problem> { service.synchronize(item) }.status)
            assertTrue(db.rows.isEmpty())
            assertFalse(service.list().single().available)
        }
    }

    @Test fun archiveAndSealedPacketSurviveRollbackButNeedFreshAccess()=runTest {
        entries.forEachIndexed { index,row ->
            val db=Memory()
            val vue=Vue(listOf(row))
            var identity=alice
            var permitted=true
            val packets=mutableListOf<String>()
            val client=Client(Transport { path,method,body ->
                when {
                    path=="/api/user/checkAuth" -> identity
                    path==session -> if(permitted) allowed else denied
                    path==history -> if(permitted) writable else Response(401)
                    method=="GET" -> { assertTrue(permitted);snapshot(index) }
                    else -> {
                        assertTrue(permitted)
                        assertEquals("PATCH",method)
                        assertEquals("/api"+requireNotNull(priorTarget(row.key,7)).endpoint,path)
                        packets.add(requireNotNull(body))
                        val packet=WireJson.parseToJsonElement(body).jsonObject
                        if (packets.size==1) Response(0) else Response(200,buildJsonObject {
                            put("fromVersion",3);put("version",4)
                            put("mutationId",packet.getValue("mutationId"));put("patches",packet.getValue("patches"))
                        }.toString())
                    }
                }
            },db,prior=vue)
            suspend fun open():Recovery {
                client.account.restore()
                return client.workspace(client.account.state.value).recovery
            }
            open()
            vue.entries=emptyList()
            val first=open()
            val item=first.list().single()
            assertFailsWith<Problem> { first.synchronize(item) }
            val attempt="account:7:recovery:attempt:"+row.key
            assertTrue(db.rows.getValue(attempt).startsWith(sealedPriorAttempt))
            assertTrue(db.rows.values.none { "private edit" in it || "secret" in it })
            identity=Response(200,"""{"auth":true,"user":{"id":9,"login":"bob"}}""")
            assertTrue(open().list().isEmpty())
            assertNull(db.rows[attempt])
            identity=alice
            permitted=false
            val resumed=open()
            assertFalse(resumed.list().single().available)
            assertEquals(7L,client.account.state.value.user?.id)
            assertFailsWith<Problem> { resumed.synchronize(item) }
            assertEquals(1,packets.size)
            permitted=true
            resumed.synchronize(resumed.list().single())
            assertEquals(2,packets.size)
            assertEquals(packets.first(),packets.last())
            assertNull(db.rows[attempt])
            assertTrue(open().list().isEmpty())
        }
    }
}
