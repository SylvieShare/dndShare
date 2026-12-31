package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import android.view.KeyEvent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorldNavigationTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun directRoomAndFilteredCursor() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="world-navigation")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        ui.waitUntil(20000) { ui.onAllNodesWithText("Аделина").onFirst().isDisplayed() }
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/sessions/table?view=locations&location=43"),current,MainActivity::class.java))
        }
        AndroidStorage(ui.activity.applicationContext).use { store ->
            fun saved()=runBlocking { store.read("account:7:world-position:table") }
                ?.let { Json.parseToJsonElement(it).jsonObject }
            fun selected(id:Int) {
                ui.waitUntil(18000) { saved()?.get("focus")?.let { it as? JsonObject }?.get("id")==JsonPrimitive(id) }
            }
            selected(43)
            ui.waitUntil(10000) { saved()?.get("expanded")?.jsonArray?.containsAll(listOf(JsonPrimitive(41),JsonPrimitive(42)))==true }
            ui.onAllNodesWithText("Зал с очагом").onFirst().assertIsDisplayed()
            val field=ui.onNode(hasSetTextAction() and hasAnyAncestor(hasScrollAction()))
            field.performClick().performTextReplacement("Quay")
            ui.waitUntil(8000) { ui.onAllNodesWithText("Quay 1").onFirst().isDisplayed() }
            val keyboard=InstrumentationRegistry.getInstrumentation()
            keyboard.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
            selected(124)
            ui.waitUntil(8000) { ui.onAllNodesWithText("Quay 24").onFirst().isDisplayed() }
            keyboard.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
            selected(123)
            keyboard.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            selected(124)
        }
    }
}
