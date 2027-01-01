package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Fresh wizard-picks fixture. No customer data or real creation. */
@RunWith(AndroidJUnit4::class)
class WizardSpellPreviewTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun text(label:String) = ui.onAllNodesWithText(label, useUnmergedTree=true).onFirst()
    private fun waitFor(label:String) = ui.waitUntil(20000) { text(label).isDisplayed() }

    @Test fun readAnotherCantripAtLimitAndReturn() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="wizard-picks")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        waitFor("Аделина")
        val key="account:7:wizard:1"
        AndroidStorage(ui.activity).use { storage ->
            fun saved()=runBlocking { storage.read(key) }
            val seed="""{"editionId":1,"version":"2014","name":"Мира","step":2,
                "selected":{"race":50,"charClass":51},"choices":{"cantrips":["53"]}}"""
            assertTrue(runBlocking { storage.replace(key,null,seed) })
            ui.runOnUiThread {
                val activity=ui.activity
                activity.startActivity(Intent(Intent.ACTION_VIEW,
                    Uri.parse("dndshare-preview://open/chars/new"),activity,MainActivity::class.java))
            }
            val details = ui.onNodeWithContentDescription("Описание · Свет", useUnmergedTree = true)
            ui.waitUntil(20000) { ui.onAllNodesWithContentDescription("Описание · Свет", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty() }
            val before = saved()
            details.performScrollTo().performTouchInput { click() }
            waitFor("1 час")
            ui.onNodeWithText("КОМПОНЕНТЫ", useUnmergedTree = true).assertExists()
            ui.onNode(hasText("Закрыть") and hasAnyAncestor(isDialog())).performClick()
            ui.waitUntil(10000) { details.isDisplayed() }
            assertEquals(before, saved())
            val choices = Json.parseToJsonElement(requireNotNull(saved())).jsonObject.getValue("choices")
            assertEquals(Json.parseToJsonElement("""["53"]"""), choices.jsonObject["cantrips"])
        }
    }
}
