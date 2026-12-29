package ru.dndshare.preview

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.dndshare.client.character.creation.CreationDraft
import ru.dndshare.data.*

@RunWith(AndroidJUnit4::class)
class CreationRestartTest {
    @Test fun resumeCreationWithOriginalIds() = runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName=="ru.dndshare.preview.smoke")
        val phase=InstrumentationRegistry.getArguments().getString("phase") ?: "both"
        require(phase in setOf("hold","resume","both"))
        val proof=context.filesDir.resolve("creation-restart.packet")
        val invite=Invitation("island","Остров")
        val draft=CreationDraft(editionId=2,version="2024",name="Лиса")
        suspend fun run(resume:Boolean) {
            var sends=0
            val transport=Transport { path,method,raw ->
                when {
                    path=="/api/user/checkAuth" -> Response(200,"""{"auth":true,"user":{"id":7295,"login":"fixture"}}""")
                    method=="PUT" && path.startsWith("/api/chars/creation/") -> {
                        assertEquals(1,++sends)
                        val packet=path+"\n"+requireNotNull(raw)
                        if (resume) {
                            assertTrue("Creation changed",proof.readText()==packet)
                            Response(200,"""{"uuid":"hero","charId":41}""")
                        } else {
                            val temp=context.filesDir.resolve("creation-restart.pending")
                            temp.writeText(packet)
                            assertTrue(temp.length()>300000)
                            assertTrue(temp.renameTo(proof))
                            if (phase=="hold") { delay(90000);error("Process was not stopped") }
                            Response(0)
                        }
                    }
                    else -> error("Unexpected $method $path")
                }
            }
            AndroidStorage(context).use { storage ->
                val client=Client(transport,storage)
                client.account.restore()
                val repo=client.workspace(client.account.state.value).characters
                val editor=repo.openWizard(draft.copy(name=""))
                if (!resume) {
                    editor.save(draft)
                    val doc=buildJsonObject {
                        put("values",buildJsonObject {
                            put("uid",kotlin.uuid.Uuid.random().toString())
                            put("notes","Глава первая. ".repeat(16000))
                        })
                    }
                    val failure=runCatching { editor.create(repo,draft,1,2,doc,81,invite) }.exceptionOrNull()
                    assertEquals(0,(failure as Problem).status)
                } else {
                    val pending=requireNotNull(editor.pendingCreation.value)
                    assertEquals(0,sends)
                    assertEquals(draft,editor.initial)
                    assertEquals(invite,pending.invitation)
                    assertEquals(81L,pending.iconId)
                    assertEquals("hero",editor.retryCreation(repo,pending).uuid)
                    assertNull(repo.draft(2))
                    assertNull(repo.openWizard(draft).pendingCreation.value)
                }
                assertEquals(1,sends)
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
