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

@RunWith(AndroidJUnit4::class)
class WizardIconTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun button(label:String) = ui.onNodeWithText(label)
    private fun waitFor(label:String) = ui.waitUntil(20000) {
        ui.onAllNodesWithText(label,useUnmergedTree=true).onFirst().isDisplayed()
    }
    private fun submitPartial() {
        waitFor("Неполный\nлист")
        button("Неполный\nлист").performClick()
        waitFor("Создать неполный лист?")
        ui.onNode(hasText("Создать") and hasAnyAncestor(isDialog())).performClick()
    }

    @Test fun keepPortraitWhenIconIsRejected() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="wizard-icon")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        waitFor("Аделина")
        val key="account:7:wizard:1"
        AndroidStorage(ui.activity).use { storage ->
            fun saved()=runBlocking { storage.read(key) }?.let { Json.parseToJsonElement(it).jsonObject }
            val seed="""{"editionId":1,"version":"2014","name":"Руна","step":0,
                "selected":{"race":50,"charClass":51,"background":52},"iconUploadId":8822,
                "portraitUpload":{"upload_id":9001,"url":"/api/storage/images/9001"}}"""
            assertTrue(runBlocking { storage.replace(key,null,seed) })
            ui.runOnUiThread {
                val activity=ui.activity
                activity.startActivity(Intent(Intent.ACTION_VIEW,
                    Uri.parse("dndshare-preview://open/chars/new"),activity,MainActivity::class.java))
            }
            waitFor("Все источники")
            submitPartial()
            waitFor("Иконка недоступна")
            val before=requireNotNull(saved())
            assertEquals(JsonPrimitive(8822),before["iconUploadId"])
            assertEquals(JsonPrimitive("Руна"),before["name"])
            assertEquals(JsonPrimitive(9001),before.getValue("portraitUpload").jsonObject["upload_id"])
            button("Оставить").performClick()
            ui.waitUntil(8000) { ui.onAllNodesWithText("Оставить").fetchSemanticsNodes().isEmpty() }
            assertEquals(before,saved())
            submitPartial()
            waitFor("Иконка недоступна")
            button("Убрать иконку").performClick()
            ui.waitUntil(8000) { saved()?.get("iconUploadId")==JsonNull }
            assertEquals(JsonObject(before+("iconUploadId" to JsonNull)),saved())
            ui.waitUntil(8000) { ui.onAllNodesWithText("Убрать иконку").fetchSemanticsNodes().isEmpty() }
            submitPartial()
            waitFor("Руна")
            assertNull(saved())
        }
    }
}
