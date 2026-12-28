package ru.dndshare.preview

import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.dndshare.data.*

/** Only the presentation port is simulated. The account, character, gallery and menus
 * are the real Compose app connected to the loopback smoke fixture. */
@RunWith(AndroidJUnit4::class)
class CoverControlsTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    private class Display:GalleryDisplay {
        override val access=MutableStateFlow(CoverAccess(true,true))
        override val status=MutableStateFlow(CoverStatus())
        override fun show(owner:String,photos:List<CoverPhoto>,uid:String?) {
            assertEquals("portrait",owner)
            val photo=photos.single()
            assertEquals(listOf("/api/storage/images/9001"),photo.full)
            assertEquals("harbour",photo.uid)
            status.value=CoverStatus(owner,uid ?: photo.uid,automatic=uid==null,visible=true)
        }
        override fun update(owner:String,photos:List<CoverPhoto>)=Unit
        override fun pause(owner:String) { status.value=status.value.copy(automatic=false) }
        override fun stop(owner:String) { status.value=CoverStatus() }
    }

    private fun waitFor(matcher:SemanticsMatcher) {
        ui.waitUntil(15000) { ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun capture(name:String) {
        ui.waitForIdle()
        val instrument=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        val frame=instrument.uiAutomation.takeScreenshot() ?: error("No emulator frame")
        val dir=requireNotNull(instrument.targetContext.getExternalFilesDir(null))
        try {
            dir.resolve("$name.png").outputStream().use { out ->
                check(frame.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out))
            }
        } finally { frame.recycle() }
    }

    @Test fun gallerySupportsAutomaticPauseManualAndStop() {
        val display=Display()
        val navigation=Navigation("/char/portrait?tab=personality")
        ui.runOnUiThread {
            val app=ui.activity.application as PreviewApplication
            val picker=ui.activity.photos
            ui.activity.setContent {
                CompositionLocalProvider(LocalGalleryDisplay provides display) {
                    DndApp(app.client,app.platform,navigation,engine=SheetEngine,photos=picker)
                }
            }
        }
        waitFor(hasContentDescription("Внешний экран"))
        val button=ui.onNodeWithContentDescription("Внешний экран")
        button.performScrollTo().performClick()
        ui.onNodeWithText("Автопоказ").assertIsDisplayed()
        val toggle=ui.onNode(isToggleable())
        toggle.performClick()
        ui.waitUntil(3000) { display.status.value.automatic }
        capture("cover-automatic")
        toggle.performClick()
        ui.waitUntil(3000) { !display.status.value.automatic }
        assertTrue(display.status.value.visible)
        ui.onNodeWithText("Остановить показ").performClick()
        ui.waitUntil(3000) { !display.status.value.visible }
        waitFor(hasContentDescription("Порт.png"))
        ui.onNodeWithContentDescription("Порт.png").performScrollTo().performClick()
        ui.onNodeWithText("На внешний экран").assertIsDisplayed()
        ui.onNodeWithText("Скачать изображение").assertExists()
        ui.onNodeWithText("Удалить").assertExists()
        capture("cover-actions")
        ui.onNodeWithText("На внешний экран").performClick()
        ui.waitUntil(3000) { display.status.value.visible }
        assertFalse(display.status.value.automatic)
        ui.onNodeWithText("На экране",useUnmergedTree=true).assertExists()
        ui.runOnUiThread { display.access.value=CoverAccess(true,false,"Разверните устройство") }
        button.performScrollTo().performClick()
        ui.onNodeWithText("Разверните устройство").assertExists()
        capture("cover-unavailable")
        ui.onNodeWithText("Остановить показ").performClick()
        ui.waitUntil(3000) { display.status.value.owner.isEmpty() }
        ui.runOnUiThread { display.access.value=CoverAccess() }
        button.assertDoesNotExist()
    }
}
