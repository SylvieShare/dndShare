package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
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
class StoryRecoveryTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun explicitFitPersistsAndManualZoomTakesOver() {
        val args=InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("fixture")=="story-fit")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        ui.waitUntil(20000) { ui.onAllNodesWithText("Аделина").onFirst().isDisplayed() }
        AndroidStorage(ui.activity.applicationContext).use { store ->
            val key="account:7:story-board:table:blocks:11:camera"
            fun camera()=runBlocking { store.read(key) }?.let { Json.parseToJsonElement(it).jsonObject }
            if(args.getString("phase")=="fit"){
                check(runBlocking { store.replace("account:7:story-position:table",null,
                    """{"arc":5,"chapter":1,"scene":11}""") })
            }
            ui.runOnUiThread {
                val current=ui.activity
                current.startActivity(Intent(Intent.ACTION_VIEW,
                    Uri.parse("dndshare-preview://open/sessions/table?view=story"),current,MainActivity::class.java))
            }
            val fit=ui.onNodeWithText("Вписать")
            ui.waitUntil(20000) { fit.isDisplayed() }
            if(args.getString("phase")=="fit")fit.performClick()
            ui.waitUntil(10000) { camera()?.get("fitted")==JsonPrimitive(true) && ui.onAllNodes(isSelected() and hasText("Вписать")).fetchSemanticsNodes().isNotEmpty() }
            val previous=checkNotNull(camera())["scale"]!!.jsonPrimitive.float
            check(previous in .15f..1f)
            if(args.getString("phase")=="zoom") {
                ui.onNode(hasText("+") and hasAnySibling(hasText("Вписать"))).performClick()
                ui.waitUntil(10000) {
                    val current=camera()
                    current!=null && current["fitted"]!=JsonPrimitive(true) && current["scale"]!!.jsonPrimitive.float>previous
                }
                fit.assertIsNotSelected()
            }
        }
    }

    @Test fun missingSceneReturnsToChapterAcrossRestarts() {
        val args=InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("fixture")=="story-recovery")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        ui.waitUntil(20000) { ui.onAllNodesWithText("Аделина").onFirst().isDisplayed() }
        val key="account:7:story-position:table"
        AndroidStorage(ui.activity.applicationContext).use { store ->
            if(args.getString("phase")=="deleted") {
                check(runBlocking { store.replace(key,null,"""{"arc":5,"chapter":1,"scene":11}""") })
            }
            ui.runOnUiThread {
                val current=ui.activity
                current.startActivity(Intent(Intent.ACTION_VIEW,
                    Uri.parse("dndshare-preview://open/sessions/table?view=story"),current,MainActivity::class.java))
            }
            ui.waitUntil(20000) { ui.onAllNodesWithText("К главам").onFirst().isDisplayed() }
            ui.waitUntil(10000) {
                val raw=runBlocking { store.read(key) }
                raw!=null && Json.parseToJsonElement(raw).jsonObject.let {
                    it["arc"]==JsonPrimitive(5) && it["chapter"]==JsonPrimitive(1) && it["scene"]==JsonNull
                }
            }
            ui.onNodeWithText("К сценам").assertDoesNotExist()
        }
    }
}
