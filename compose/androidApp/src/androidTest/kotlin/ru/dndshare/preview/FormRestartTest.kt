package ru.dndshare.preview

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.dndshare.data.*

/** Run hold, resume and verify in separate smoke processes on the same device. */
@RunWith(AndroidJUnit4::class)
class FormRestartTest {
    private fun title(value:String)=buildJsonObject { put("name",value) }

    @Test fun recoverFormsWithoutSubmittingOrRestoringRevokedData()=runBlocking {
        val app=InstrumentationRegistry.getInstrumentation().targetContext
        require(app.packageName=="ru.dndshare.preview.smoke")
        val phase=InstrumentationRegistry.getArguments().getString("phase")
        val phases=listOf("hold","resume","verify")
        require(phase==null || phase in phases)
        var role="gm"
        val api=Transport { path,method,_ ->
            assertEquals("GET",method)
            when(path) {
                "/api/user/checkAuth" -> Response(200,"""{"auth":true,"user":{"id":7341,"login":"forms"}}""")
                "/api/sessions/room" -> Response(200,"""{"session":{"uuid":"room","name":"Маяк","status":"active"},"myRole":"$role"}""")
                else -> error(path)
            }
        }
        val original=title("Исходное")
        val remote=title("Сервер")
        val mine=title("Черновик")
        for (step in phases.filter { phase==null || it==phase }) {
            AndroidStorage(app).use { storage ->
                val client=Client(api,storage)
                client.account.restore()
                val space=client.workspace(client.account.state.value)
                val forms=space.formDrafts
                val item=forms.item(1,8,2)
                val word=forms.word(1,1,2)
                val otherEdition=forms.item(2,8,2)
                fun world()=forms.world("room",StoryKind.Npc,2,field="name")
                val otherWorld=forms.world("room2",StoryKind.Npc,2,field="name")
                if(step!="verify")assertTrue(space.sessions.get("room").master)
                assertFalse(otherEdition.hasChanges(original))
                when(step){
                    "hold" -> for(slot in listOf(item,word,world(),otherWorld)){
                        assertNull(slot.open(original))
                        slot.save(mine)
                    }
                    "resume" -> {
                        assertEquals(mine,word.open(original))
                        word.finish()
                        try {
                            item.open(remote)
                            fail("Remote changes must be reviewed")
                        } catch(conflict:EditConflict) {
                            assertEquals(mine,conflict.draft)
                            assertTrue(conflict.differences.isNotEmpty())
                            item.rebase(remote,conflict.draft)
                        }
                        val active=world()
                        assertEquals(mine,active.open(original))
                        role="player"
                        assertFalse(space.sessions.get("room").master)
                        active.save(title("Позднее изменение"))
                        assertFalse(world().hasChanges(original))
                        assertTrue(otherWorld.hasChanges(original))
                    }
                    "verify" -> {
                        assertFalse(world().hasChanges(original))
                        assertFalse(word.hasChanges(original))
                        assertEquals(mine,item.open(remote))
                        assertEquals(mine,otherWorld.open(original))
                        item.finish()
                        otherWorld.finish()
                    }
                }
            }
        }
    }
}
