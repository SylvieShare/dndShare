package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Fresh runner per phase. Only the local smoke API is disconnected, not the device network. */
@RunWith(AndroidJUnit4::class)
class OfflineDeliveryTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun queuedWoundAcrossProcesses() {
        val args=InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("fixture")=="offline-delivery")
        val phase=args.getString("phase")
        require(phase in listOf("warm","offline","resume","reconnect"))
        val app=ui.activity.application as PreviewApplication
        check(app.packageName=="ru.dndshare.preview.smoke")
        val state=runBlocking { withTimeout(15000) { app.client.account.state.first { !it.checking && it.user?.id==7L } } }
        assertEquals(phase=="offline" || phase=="reconnect",state.offline)
        val repo=app.client.workspace(state).characters
        fun cached()=runBlocking { repo.cached("night") }
        if (phase=="resume" || phase=="reconnect") {
            if (phase=="reconnect") {
                assertTrue(state.connectionLost)
                assertTrue(requireNotNull(cached()).pending)
            }
            // Stay on the list: the global queue must deliver without reopening the character.
            ui.waitUntil(15000) { cached()?.sheet?.version==2L }
            val saved=requireNotNull(cached())
            assertFalse(app.client.account.state.value.offline)
            assertFalse(saved.pending)
            assertNull(saved.draft.sending)
            assertEquals("bashing",saved.sheet.values.getValue("health").jsonArray.first().jsonPrimitive.content)
        } else {
            ui.runOnUiThread {
                val current=ui.activity
                current.startActivity(Intent(Intent.ACTION_VIEW,
                    Uri.parse("dndshare-preview://open/char/night"),current,MainActivity::class.java))
            }
            val wound=ui.onNodeWithContentDescription("Царапина · Нет ранения",useUnmergedTree=true)
            ui.waitUntil(20000) { wound.isDisplayed() }
            assertEquals(1L,cached()?.sheet?.version)
            if (phase=="offline") {
                wound.performClick()
                ui.waitUntil(8000) { cached()?.pending==true }
                ui.waitForIdle()
                val saved=requireNotNull(cached())
                assertEquals(1,saved.draft.edits.size)
                assertNull(saved.draft.sending)
                assertEquals("bashing",saved.displayed.values.getValue("health").jsonArray.first().jsonPrimitive.content)
                ui.onNodeWithContentDescription("Царапина · /",useUnmergedTree=true).assertIsDisplayed()
            }
        }
        println("Offline delivery $phase pid="+android.os.Process.myPid())
    }
}
