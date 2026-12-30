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

/** Only the smoke package, a synthetic owner and an in-memory server. The external
 * runner stops the Android process after receiving a packet, before its reply. */
@RunWith(AndroidJUnit4::class)
class SheetRestartTest {
    @Test fun replayAfterInterruptedWrite() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "ru.dndshare.preview.smoke")
        val phase = InstrumentationRegistry.getArguments().getString("phase") ?: "both"
        require(phase in setOf("hold","resume","both"))
        val proof = context.filesDir.resolve("sheet-restart.packet")
        val owner = 7293L
        val id = "restart-test"
        val changes = listOf(SheetPatch(path = sheetPath("values","notes"), value = JsonPrimitive("После возврата")))
        suspend fun run(resume: Boolean) {
            var attempts = 0
            val endpoint = "/api/char/$id"
            val transport = Transport { path, method, body ->
                when {
                    path == "/api/user/checkAuth" -> Response(200,"""{"auth":true,"user":{"id":$owner,"login":"fixture"}}""")
                    path == endpoint && method == "GET" && !resume ->
                        Response(200,"""{"templateName":"DND5","data":{"values":{"notes":"Из Vue","hp":{"current":21,"max":29}}},"version":3,"userId":$owner}""")
                    path == endpoint && method == "GET" && resume && attempts==1 ->
                        Response(200,"""{"templateName":"DND5","data":{"values":{"hp":{"max":29,"current":21},"notes":"После возврата"}},"version":4,"userId":$owner}""")
                    path == "$endpoint/data" && method == "PATCH" -> {
                        assertEquals(1, ++attempts)
                        val packet = requireNotNull(body)
                        val parsed = WireJson.parseToJsonElement(packet).jsonObject
                        assertEquals(3L, parsed.getValue("baseVersion").jsonPrimitive.long)
                        if (!resume) {
                            proof.writeText(packet)
                            if (phase == "hold") {
                                delay(90000)
                                throw AssertionError("External stop was not observed")
                            }
                            Response(0)
                        } else {
                            assertEquals(proof.readText(), packet)
                            val receipt = SheetChange(3,4,parsed.text("mutationId"),changes)
                            Response(200,WireJson.encodeToString(receipt))
                        }
                    }
                    else -> error("Unexpected $method $path")
                }
            }
            AndroidStorage(context).use { storage ->
                val client = Client(transport,storage)
                client.account.restore()
                val repo = client.workspace(client.account.state.value).characters
                if (!resume) {
                    val previous = repo.open(id)
                    assertFalse(previous.pending)
                    repo.edit(id,previous,changes)
                    assertEquals(0,(runCatching { repo.flush(id) }.exceptionOrNull() as Problem).status)
                } else {
                    val pending = repo.open(id)
                    assertTrue(pending.pending)
                    assertEquals("Из Vue",pending.sheet.values.text("notes"))
                    assertEquals("После возврата",pending.displayed.values.text("notes"))
                    assertEquals(pending.draft.edits.single().id, pending.draft.sending?.mutationId)
                    val saved = repo.flush(id)
                    assertEquals(4L,saved.sheet.version)
                    assertEquals("После возврата",saved.sheet.values.text("notes"))
                    assertFalse(saved.pending)
                    assertNull(saved.draft.sending)
                    assertEquals(saved,repo.cached(id))
                    assertEquals(saved,repo.flush(id))
                    val key="account:$owner:sheet:$id"
                    val before=requireNotNull(storage.read(key))
                    assertEquals(saved,repo.open(id))
                    assertEquals(before,storage.read(key))
                    assertEquals(before,WireJson.encodeToString(saved))
                }
                assertEquals(1,attempts)
            }
        }
        if (phase != "resume") run(false)
        if (phase != "hold") {
            run(true)
            proof.delete()
        }
        Unit
    }
}
