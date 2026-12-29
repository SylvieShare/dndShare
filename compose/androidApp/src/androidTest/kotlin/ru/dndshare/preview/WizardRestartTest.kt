package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import android.os.Process
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Only the local Android fixture driver can release the held input by stopping this process. */
@RunWith(AndroidJUnit4::class)
class WizardRestartTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun restoreLastInputAcrossProcesses() {
        val args=InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("fixture")=="wizard-restart")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        val edition=requireNotNull(args.getString("edition")).toInt()
        val resume=args.getString("phase")=="resume"
        val names=linkedMapOf(1 to "Яна",2 to "Руна",4 to "Найт")
        val expected=names.getValue(edition)
        val app=ui.activity.application as PreviewApplication
        ui.waitUntil(20000) {
            val state=app.client.account.state.value
            !state.checking && state.user?.id==7L && state.edition?.sourceVersionId==edition.toLong()
        }
        fun key(id:Int)="account:7:" + if(id==4) "red-wizard:4" else "wizard:$id"
        AndroidStorage(ui.activity).use { storage ->
            fun saved(id:Int)=runBlocking { storage.read(key(id)) }?.let { Json.parseToJsonElement(it).jsonObject }
            // Before the UI opens, check all slots left by earlier process runs.
            for ((id,name) in names) {
                val row=saved(id)
                if (id<edition || (resume && id==edition)) {
                    assertEquals("name in slot $id",JsonPrimitive(name),row?.get("name"))
                    assertEquals(JsonPrimitive(if (id==4) 6 else 5),row?.get("step"))
                    if (id!=4) assertEquals(JsonPrimitive(id),row?.get("editionId"))
                } else assertNull("Unexpected draft $id. Start with a clean smoke installation.",row)
            }
            if (!resume) {
                val seed=if (edition==4) """{"step":6,"name":"Черновик"}"""
                    else """{"editionId":$edition,"version":"${if(edition==1) "2014" else "2024"}","step":5,"name":"Черновик"}"""
                assertTrue(runBlocking { storage.replace(key(edition),null,seed) })
            }
            ui.runOnUiThread {
                val activity=ui.activity
                activity.startActivity(Intent(Intent.ACTION_VIEW,
                    Uri.parse("dndshare-preview://open/chars/new"),activity,MainActivity::class.java))
            }
            val field=hasSetTextAction() and hasText(if(resume) expected else "Черновик")
            ui.waitUntil(20000) { ui.onAllNodes(field).fetchSemanticsNodes().isNotEmpty() }
            ui.onNode(field).assertIsDisplayed()
            if (!resume) {
                ui.onNode(field).performTextReplacement(expected)
                // No idle wait or storage read after typing. The host checks the PID before force-stop.
                val url=URL("http://127.0.0.1:18645/api/test/last-input/$edition/${Process.myPid()}")
                val connection=url.openConnection() as HttpURLConnection
                connection.requestMethod="POST"
                connection.connectTimeout=5000
                connection.readTimeout=30000
                try { error("Expected process stop, got HTTP ${connection.responseCode}") }
                finally { connection.disconnect() }
            }
        }
    }
}
