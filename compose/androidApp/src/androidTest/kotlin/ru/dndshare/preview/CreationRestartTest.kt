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
    /** Synthetic prior-site reader. Android has no access to the browser's localStorage. */
    @Test fun preserveWizardAlternatives()=runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName=="ru.dndshare.preview.smoke")
        val phase=InstrumentationRegistry.getArguments().getString("phase") ?: "both"
        require(phase in setOf("hold","resume","both"))
        val kind=PriorWizardKind.ClassicDnd
        val base=CreationDraft(editionId=2,version="2024",name="Лиса")
        val server=Transport { path,_,_->
            require(path=="/api/user/checkAuth")
            Response(200,"""{"auth":true,"user":{"id":7295,"login":"fixture"}}""")
        }
        var priorName="Руна"
        val reader=object:PriorStorage,PriorWizardStorage {
            override suspend fun read(account:Long)=emptyList<PriorRecord>()
            override suspend fun wizard(owner:Long?,kind:PriorWizardKind):PriorRecord {
                check(owner==7295L)
                return PriorRecord(kind.storageKey,priorName,(if (priorName=="Руна") "a" else "b").repeat(64))
            }
        }
        suspend fun run(resume:Boolean) {
            AndroidStorage(context).use { storage ->
                val client=Client(server,storage,prior=if (resume) null else reader)
                client.account.restore()
                val space=client.workspace(client.account.state.value)
                val checkpoint=space.characters.openWizard(base)
                val source=space.priorWizards
                suspend fun offers()=checkpoint.offers(source,kind) { base.copy(name=it) }.rows
                if (!resume) {
                    checkpoint.save(base)
                    val one=checkpoint.accept(source,offers().single(),base)
                    priorName="Тень"
                    val next=offers()
                    assertEquals(listOf("Тень","Лиса"),next.map { it.value.name })
                    checkpoint.accept(source,next.first(),one)
                } else {
                    assertEquals("Тень",checkpoint.initial.name)
                    val older=offers()
                    assertEquals(listOf("Руна","Лиса"),older.map { it.value.name })
                    assertEquals(base,checkpoint.accept(source,older.last(),checkpoint.initial))
                    assertEquals(listOf("Тень","Руна"),offers().map { it.value.name })
                }
            }
        }
        if (phase!="resume") run(false)
        if (phase!="hold") run(true)
        println("Wizard alternatives $phase pid="+android.os.Process.myPid())
    }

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
