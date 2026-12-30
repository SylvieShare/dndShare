package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class PriorRedRollTest {
    private val id="63000000-0000-4000-8000-000000000001"
    private val action="63000000-0000-4000-8000-000000000002"
    private val key="account:7:red-roll:$id"
    private val raw="""{"actionId":"$action","kind":"initiative","title":"Инициатива","version":9,"luck":1}"""
    private fun row(payload:String=raw,source:String=key)=PriorRecord(source,payload,
        java.security.MessageDigest.getInstance("SHA-256").digest(payload.encodeToByteArray()).toHexString())
    private val allowed=Response(200,"""{"changes":[]}""")
    private val actor=Response(200,"""{"data":{"system":"cyberpunk-red","values":{"identity":{"handle":"Астра"}}}}""")
    private val receipt=Response(200,"""{"version":10,"roll":{"total":15,"luckSpent":1}}""")

    @Test fun delayedReceiptUsesTheOriginalIdAndLeavesVueUntouched()=runTest {
        val db=Memory()
        val calls=mutableListOf<String>()
        val source=PriorStorage { listOf(row(),row(source=key.replace(":7:",":70:"))) }
        fun service()=Recovery(source,7,Transport { path,method,body ->
            if(method=="GET"){
                if(path=="/api/char/$id")actor else {
                    assertEquals("/api/char/$id/history?before=1",path)
                    allowed
                }
            }else{
                assertEquals("POST",method)
                assertEquals("/api/char/$id/red-roll",path)
                calls+=requireNotNull(body)
                if(calls.size==1)Response(0) else receipt
            }
        },db)
        val offer=service().list().single()
        assertTrue(calls.isEmpty())
        assertEquals("Астра",offer.actor)
        assertEquals(9L,offer.version)
        assertEquals(PriorType.RedRoll,offer.type)
        assertContains(offer.fields,"Удача · 1")
        assertFailsWith<Problem>{service().synchronize(offer)}
        assertTrue(service().list().single().available)
        val result=service().synchronize(offer)
        assertEquals(JsonPrimitive(15),result?.get("total"))
        assertEquals(listOf(raw,raw),calls)
        assertTrue(service().list().single().synchronized)
        assertFailsWith<Problem>{service().synchronize(offer)}
        assertEquals(2,calls.size)
        assertEquals(raw,source.selected(7,key)?.value)
        assertFalse(db.rows.values.any { action in it })
    }

    @Test fun noSendAfterSourceChangeRevocationOrNewLocalCommand()=runTest {
        var current=row()
        var access=true
        val db=Memory()
        val service=Recovery(PriorStorage { listOf(current) },7,Transport { path,method,_ ->
            assertEquals("GET",method)
            if(!access)Response(403) else if(path.endsWith(id))actor else allowed
        },db)
        val offer=service.list().single()
        current=row(raw.replace("Инициатива","Другое"))
        assertEquals(409,assertFailsWith<Problem>{service.synchronize(offer)}.status)
        current=row().copy(archived=true)
        assertEquals(409,assertFailsWith<Problem>{service.synchronize(offer)}.status)
        current=row()
        db.rows["red-roll:$id"]="new"
        assertEquals(409,assertFailsWith<Problem>{service.synchronize(offer)}.status)
        assertEquals("new",db.rows.remove("red-roll:$id"))
        access=false
        assertEquals(403,assertFailsWith<Problem>{service.synchronize(offer)}.status)
        val locked=service.list().single()
        assertFalse(locked.available)
        assertEquals("",locked.id)
        assertTrue(locked.fields.isEmpty())
        assertTrue(db.rows.isEmpty())
    }

    @Test fun sealedCopySurvivesLegacyCleanupAndRetiresOnlyOnReceipt()=runTest {
        val db=Memory()
        var identity=alice
        var rows=listOf(row())
        var sent=0
        val legacy=object:PriorMigrationSource {
            override suspend fun read(account:Long)=rows
            override suspend fun wizard(owner:Long?,kind:PriorWizardKind):PriorRecord?=null
            override suspend fun confirmedWizard(owner:Long,kind:PriorWizardKind):PriorRecord?=null
        }
        val client=Client(Transport { path,_,body ->
            when(path){
                "/api/user/checkAuth" -> identity
                "/api/char/$id/history?before=1" -> allowed
                "/api/char/$id" -> actor
                "/api/char/$id/red-roll" -> {
                    sent++
                    assertEquals(raw,body)
                    receipt
                }
                else -> error(path)
            }
        },db,prior=legacy)
        suspend fun reopen():Recovery {
            client.account.restore()
            return client.workspace(client.account.state.value).recovery
        }
        assertFalse(reopen().list().single().archived)
        rows=emptyList()
        identity=Response(200,"""{"auth":true,"user":{"id":9,"login":"bob"}}""")
        assertTrue(reopen().list().isEmpty())
        assertFalse(db.rows.values.any { action in it })
        identity=alice
        val recovery=reopen()
        val offer=recovery.list().single()
        assertTrue(offer.archived)
        assertEquals(0,sent)
        assertEquals(JsonPrimitive(15),recovery.synchronize(offer)?.get("total"))
        assertTrue(reopen().list().isEmpty())
        assertEquals(1,sent)
    }

    @Test fun recoveryExplainsTheActualRiskBeforeSending()=runTest {
        var current=row()
        val service=Recovery(PriorStorage { listOf(current) },7,Transport { path,method,_ ->
            assertEquals("GET",method)
            if(path.endsWith(id))actor else allowed
        },Memory())
        suspend fun offer(kind:String,mode:String=""):PriorItem {
            current=row(raw.replace("initiative",kind).replace("Инициатива","")
                .replace("\"luck\":1","\"mode\":\"$mode\""))
            return service.list().single()
        }
        assertNull(offer("initiative").warning)
        assertNull(offer("interface","scanner").warning)
        assertNull(offer("interface","speed").warning)
        for ((kind,risk) in mapOf("attack" to "боеприпасы", "death" to "погибнет",
            "damage" to "один раз", "net-threat" to "ЛЁД","interface" to "сетевые",
            "manufacture-medicine" to "200", "injury" to "травму")) {
            val item=offer(kind)
            assertContains(requireNotNull(item.warning),risk)
            assertNotEquals("Бросок RED",item.fields.first())
        }
    }

    @Test fun rejectedOrAmbiguousResponsesKeepTheExactCommandAvailable()=runTest {
        val db=Memory()
        var response=Response(409)
        val service=Recovery(PriorStorage { listOf(row()) },7,Transport { path,method,body ->
            if(method=="GET") { if(path.endsWith(id))actor else allowed }
            else { assertEquals(raw,body);response }
        },db)
        for(status in listOf(409,400,422,0,408,503,200)){
            response=Response(status,"not json")
            val error=assertFailsWith<Problem>{service.synchronize(service.list().single())}
            assertEquals(if(status==200)502 else status,error.status)
            val text=error.explanation()
            assertContains(text,"Запись сохранена")
            assertFalse("другом устройстве" in text)
            assertContains(text,when(status){
                409 -> "Сверьте лист"
                400,422 -> "условия действия"
                else -> "Повторите проверку"
            })
            assertTrue(service.list().single().available)
            assertTrue(db.rows.isEmpty())
        }
        response=receipt
        assertEquals(JsonPrimitive(15),service.synchronize(service.list().single())?.get("total"))
        assertTrue(service.list().single().synchronized)
    }

    @Test fun rejectMalformedKeysPacketsAndInconsistentReceipts()=runTest {
        assertNull(priorTarget(key+":queue:a",7))
        assertNull(priorTarget(key,8))
        assertNull(priorTarget("account:7:red-roll:../hero",7))
        val db=Memory()
        var current=row()
        val service=Recovery(PriorStorage { listOf(current) },7,Transport { path,method,_ ->
            if(path.endsWith(id))actor else if(method=="GET")allowed else Response(200,"""{"version":11,"roll":{"total":2}}""")
        },db)
        for(value in listOf("{}",raw.replace(action,""),raw.replace("initiative","unknown"),raw.replace(":9",":-1"))){
            current=row(value)
            assertFalse(service.list().single().available)
        }
        current=row()
        val offer=service.list().single()
        assertEquals(502,assertFailsWith<Problem>{service.synchronize(offer)}.status)
        assertTrue(service.list().single().available)
        assertTrue(db.rows.isEmpty())
    }
}
