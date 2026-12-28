package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class SheetSnapshotsTest {
    private fun doc(name:String,notes:String="")=buildJsonObject {
        put("values",buildJsonObject { put("name",name);put("notes",notes) })
    }

    private inner class Fixture:PriorStorage, PriorSheetStorage {
        val db=Memory()
        var sheet=CharacterSheet("DND5",7,doc("Лиса"),9,true,1,"DND5e",1,"2014")
        var originals=listOf(doc("Лиса","Письмо"),doc("Лиса","Тайник"),sheet.data)
        val posted=mutableListOf<JsonObject>()
        var reads=0
        var denied=false
        var lost=false
        override suspend fun read(account:Long)=emptyList<PriorRecord>()
        override suspend fun snapshots(owner:Long,id:String):PriorRecord? {
            assertEquals(7,owner.toInt())
            assertEquals("hero",id)
            reads++
            val value=JsonArray(originals).toString()
            return PriorRecord("dndshare.characterSnapshots.v1.hero",value,
                java.security.MessageDigest.getInstance("SHA-256").digest(value.encodeToByteArray()).toHexString())
        }
        val http=Transport { path,method,raw ->
            when(path) {
                "/api/user/checkAuth" -> alice
                "/api/char/hero" -> {
                    assertEquals("GET",method)
                    if (denied) Response(403) else Response(200,WireJson.encodeToString(sheet))
                }
                "/api/templates" -> Response(200,"""{"templates":[{"id":11,"name":"DND5"},{"id":12,"name":"VTM20"},{"id":13,"name":"CYBERPUNK_RED"}]}""")
                "/api/char/hero/snapshot-copy" -> {
                    assertEquals("POST",method)
                    posted+=WireJson.parseToJsonElement(requireNotNull(raw)).jsonObject
                    if (lost) Response(0) else Response(200,"""{"uuid":"new-copy","charId":91}""")
                }
                else -> error(path)
            }
        }
        suspend fun open():Workspace {
            val client=Client(http,db,prior=this)
            client.account.restore()
            return client.workspace(client.account.state.value)
        }
    }

    @Test fun previousVersionsAreNewestFirstAndOnlyTheChosenOneIsCopied()=runTest {
        val f=Fixture()
        val space=f.open()
        val saved=space.characters.open("hero")
        val versions=space.snapshots.list("hero",saved)
        assertEquals(3,versions.rows.size)
        assertTrue(versions.rows.first().matches)
        val item=versions.rows[1]
        assertEquals("Тайник",item.document.getValue("values").jsonObject.text("notes"))
        assertTrue(f.posted.isEmpty())
        assertEquals("new-copy",space.snapshots.copy(item))
        val created=f.posted.single()
        assertEquals(9,created["baseVersion"].number())
        assertTrue(created.text("clientActionId").isNotBlank())
        assertFalse("templateId" in created || "sourceVersionId" in created)
        assertEquals(doc("Лиса · снимок","Тайник"),created["data"])
        assertFalse("publicVisible" in created)
        assertEquals(saved,space.characters.cached("hero"))
        assertEquals("new-copy",space.snapshots.list("hero",saved).rows[1].copyId)
        assertEquals(409,assertFailsWith<Problem>{space.snapshots.copy(item)}.status)
        assertEquals(1,f.posted.size)
    }

    @Test fun revokedOrChangedSheetCannotExposeOrCopyAnOldEntry()=runTest {
        for (case in listOf("permission","owner","edition","version","source","action")) {
            val f=Fixture()
            val space=f.open()
            val saved=space.characters.open("hero")
            val item=space.snapshots.list("hero",saved).rows.last()
            when (case) {
                "permission" -> f.denied=true
                "owner" -> f.sheet=f.sheet.copy(userId=99)
                "edition" -> f.sheet=f.sheet.copy(sourceVersionId=3)
                "version" -> f.sheet=f.sheet.copy(version=10)
                "source" -> f.originals=f.originals.drop(1)
                "action" -> f.db.rows["account:7:d20-roll:hero"]="waiting"
            }
            assertFailsWith<Problem>{space.snapshots.copy(item)}
            if(case!="source") assertEquals(1,f.reads)
            assertTrue(f.posted.isEmpty())
        }
    }

    @Test fun lateAckAndSecondWindowCannotCreateDuplicates()=runTest {
        val f=Fixture()
        val a=f.open()
        val saved=a.characters.open("hero")
        val b=f.open()
        val original=a.snapshots.list("hero",saved).rows.last()
        val stale=b.snapshots.list("hero",saved).rows.last()
        f.lost=true
        assertEquals(0,assertFailsWith<Problem>{a.snapshots.copy(original)}.status)
        assertTrue(b.snapshots.list("hero",saved).rows.last().unconfirmed)
        assertEquals(409,assertFailsWith<Problem>{b.snapshots.copy(stale)}.status)
        assertEquals(1,f.posted.size)
        val uncertain=b.snapshots.list("hero",saved).rows.last()
        assertFailsWith<Problem>{b.snapshots.copy(uncertain)}
        f.lost=false
        assertEquals("new-copy",b.snapshots.copy(uncertain,retryConfirmed=true))
        assertFailsWith<Problem>{a.snapshots.copy(uncertain,retryConfirmed=true)}
        assertEquals(2,f.posted.size)
        assertEquals(f.posted[0],f.posted[1])
    }

    @Test fun localUndoHistoryStopsAtAnIndependentRemoteChange()=runTest {
        val f=Fixture()
        f.originals=emptyList()
        val a=f.open()
        val step=sheetHistoryStep(doc("Ада"),listOf(SheetPatch(path=sheetPath("values","name"),value=JsonPrimitive("Лиса"))))
        val stale=sheetHistoryStep(doc("Беа"),listOf(SheetPatch(path=sheetPath("values","name"),value=JsonPrimitive("Вера"))))
        val saved=SavedSheet(f.sheet,SheetDraft(undo=listOf(stale,step)))
        f.db.rows["account:7:sheet:hero"]=WireJson.encodeToString(saved)
        val row=a.snapshots.list("hero",saved).rows.single()
        assertFalse(row.legacy)
        assertEquals(doc("Ада"),row.document)
        assertEquals("new-copy",a.snapshots.copy(row))
        assertEquals(saved,a.characters.cached("hero"))
    }

    @Test fun honorsRedAndVampireNamesAndSkipsUnknownShapes()=runTest {
        for ((system,raw) in listOf(
            "CYBERPUNK_RED" to """{"system":"cyberpunk-red","values":{"identity":{"handle":"Искра","role":"tech"}}}""",
            "VTM20" to """{"values":{"char_name":"Искра","clan":"Вентру"}}""")) {
            val f=Fixture()
            val source=WireJson.parseToJsonElement(raw).jsonObject
            f.sheet=f.sheet.copy(templateName=system,data=JsonObject(source+("revision" to JsonPrimitive(3))))
            f.originals=listOf(doc("Ошибочная"),source)
            val a=f.open()
            val saved=a.characters.open("hero")
            val list=a.snapshots.list("hero",saved)
            assertNotNull(list.warning)
            a.snapshots.copy(list.rows.single())
            val result=f.sheet.copy(data=f.posted.single().getValue("data").jsonObject)
            assertEquals("Искра · снимок",result.name)
            assertEquals(9,f.posted.single()["baseVersion"].number())
        }
    }
}
