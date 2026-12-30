package ru.dndshare.preview

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*

/** A private local undo snapshot and an interrupted acknowledgement in the smoke app only. */
@RunWith(AndroidJUnit4::class)
class SnapshotRestartTest {
    @Test fun resumeCopyAfterProcessStop() = runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName=="ru.dndshare.preview.smoke")
        val phase=InstrumentationRegistry.getArguments().getString("phase") ?: "both"
        require(phase in setOf("hold","resume","both"))
        val proof=context.filesDir.resolve("snapshot-restart.packet")
        val owner=7294L
        val id="snapshot-restart"
        val notes="Тетрадь путешественника. ".repeat(11000)
        fun document(name:String)=buildJsonObject {
            put("values",buildJsonObject { put("name",name);put("notes",notes) })
        }
        val sheet=CharacterSheet("DND5",owner,document("Лиса"),9,true,1,"DND5e",1,"2014")
        val later=sheet.copy(version=10,data=document("Мира"))
        val key="account:$owner:sheet:$id"
        suspend fun run(resume:Boolean) {
            var attempts=0
            val endpoint="/api/char/$id"
            val transport=Transport { path,method,raw ->
                when {
                    path=="/api/user/checkAuth" -> Response(200,"""{"auth":true,"user":{"id":$owner,"login":"fixture"}}""")
                    path==endpoint && method=="GET" -> Response(200,WireJson.encodeToString(if (resume) later else sheet))
                    path=="$endpoint/snapshot-copy" && method=="POST" -> {
                        assertEquals(1,++attempts)
                        val packet=requireNotNull(raw)
                        val body=WireJson.parseToJsonElement(packet).jsonObject
                        assertEquals(9,body["baseVersion"].number())
                        assertEquals(document("Ада · снимок"),body["data"])
                        assertTrue(body.text("clientActionId").isNotBlank())
                        if (resume) {
                            assertTrue("Retry payload changed",proof.readText()==packet)
                            Response(200,"""{"uuid":"private-copy"}""")
                        } else {
                            val temp=context.filesDir.resolve("snapshot-restart.pending")
                            temp.writeText(packet)
                            assertTrue(temp.length()>300000)
                            assertTrue(temp.renameTo(proof))
                            if (phase=="hold") { delay(90000);throw AssertionError("Process was not stopped") }
                            Response(0)
                        }
                    }
                    else -> error("Unexpected $method $path")
                }
            }
            AndroidStorage(context).use { storage ->
                val client=Client(transport,storage)
                client.account.restore()
                val space=client.workspace(client.account.state.value)
                if (!resume) {
                    val step=sheetHistoryStep(document("Ада"),listOf(
                        SheetPatch(path=sheetPath("values","name"),value=JsonPrimitive("Лиса"))))
                    val saved=SavedSheet(sheet,SheetDraft(undo=listOf(step)))
                    assertTrue(storage.replace(key,storage.read(key),WireJson.encodeToString(saved)))
                }
                if (resume) {
                    val current=requireNotNull(space.characters.cached(id))
                    assertEquals(sheet,current.sheet)
                    val step=sheetHistoryStep(sheet.data,listOf(
                        SheetPatch(path=sheetPath("values","name"),value=JsonPrimitive("Мира"))))
                    val newer=SavedSheet(later,current.draft.copy(undo=current.draft.undo+step))
                    assertTrue(storage.replace(key,WireJson.encodeToString(current),WireJson.encodeToString(newer)))
                }
                val current=requireNotNull(space.characters.cached(id))
                assertEquals(if (resume) later else sheet,current.sheet)
                val rows=space.snapshots.list(id,current).rows
                if (resume) {
                    assertEquals(2,rows.size)
                    assertFalse(rows.first().unconfirmed)
                }
                val version=rows.last()
                assertEquals(resume,version.unconfirmed)
                if (resume) {
                    assertEquals("private-copy",space.snapshots.copy(version,retryConfirmed=true))
                    assertEquals("private-copy",space.snapshots.list(id,current).rows.last().copyId)
                } else {
                    val failure=runCatching { space.snapshots.copy(version) }.exceptionOrNull()
                    assertEquals(0,(failure as Problem).status)
                }
                assertEquals(1,attempts)
                assertEquals(current,space.characters.cached(id))
            }
        }
        if (phase!="resume") run(false)
        if (phase!="hold") {
            run(true)
            assertTrue(proof.delete())
        }
        Unit
    }
}
