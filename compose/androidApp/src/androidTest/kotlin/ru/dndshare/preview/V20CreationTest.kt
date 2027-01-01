package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class V20CreationTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    private fun visible(text:String,substring:Boolean=false):SemanticsNodeInteraction {
        val rows=ui.onAllNodesWithText(text,substring=substring,ignoreCase=true,useUnmergedTree=true)
        ui.waitUntil(20000) { rows.fetchSemanticsNodes().isNotEmpty() && rows.onFirst().isDisplayed() }
        return rows.onFirst()
    }

    @Test fun restorePortraitAndPreviewBeforeCreating() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("fixture") == "v20-create")
        check(ui.activity.packageName == "ru.dndshare.preview.smoke")
        visible("Аделина")
        val key = "account:7:wizard:3"
        val raw = android.util.Base64.decode(requireNotNull(args.getString("seed")), android.util.Base64.NO_WRAP).decodeToString()
        AndroidStorage(ui.activity.application).use { storage ->
            fun saved() = runBlocking { storage.read(key) }
            assertTrue(runBlocking { storage.replace(key, null, raw) })
            ui.runOnUiThread {
                val activity = ui.activity
                activity.startActivity(Intent(Intent.ACTION_VIEW,
                    Uri.parse("dndshare-preview://open/chars/new/vtm-v20"), activity, MainActivity::class.java))
            }
            fun preview() {
                ui.waitUntil(20000) {
                    ui.onAllNodes(hasText("Предпросмотр") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
                }
                visible("Предпросмотр").performTouchInput { click() }
                visible("К созданию")
                visible("Тореадор", true)
            }
            preview()
            ui.activityRule.scenario.recreate()
            visible("Предпросмотр")
            val restored = Json.parseToJsonElement(requireNotNull(saved())).jsonObject
            for ((field, value) in Json.parseToJsonElement(raw).jsonObject) assertEquals(field, value, restored[field])
            assertNull(runBlocking { storage.read(key+":creation") })
            preview()
            visible("К созданию").performTouchInput { click() }
            visible("Создать").performTouchInput { click() }
            visible("Тореадор", true)
            ui.waitUntil(10000) { saved() == null }
            assertNull(runBlocking { storage.read(key+":creation") })
        }
    }
}
