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

/** Fresh --wizard-choices --wizard-books fixture. No customer data or real creation. */
@RunWith(AndroidJUnit4::class)
class WizardBooksTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun text(label:String) = ui.onAllNodesWithText(label, useUnmergedTree=true).onFirst()
    private fun waitFor(label:String) = ui.waitUntil(20000) { text(label).isDisplayed() }

    @Test fun previewCancelApplyAndRestore() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="wizard-books")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        waitFor("Аделина")
        val key="account:7:wizard:1"
        AndroidStorage(ui.activity).use { storage ->
            fun saved()=runBlocking { storage.read(key) }
            val seed="""{"editionId":1,"version":"2014","name":"Мира",
                "selected":{"race":50,"charClass":51,"subclass":904,"background":52},
                "choices":{"cantrips":["1053"],"spells1":["1054"],"feats":["55"],"55|ability":["2"]},
                "buyEquipment":true,"wealth":{"classKey":"bard","gold":325,"multiplier":10,"rolls":[]},
                "cart":[{"item_id":805,"count":5,"params":{}},{"item_id":806,"count":1,"params":{}}]}"""
            assertTrue(runBlocking { storage.replace(key,null,seed) })
            ui.runOnUiThread {
                val activity=ui.activity
                activity.startActivity(Intent(Intent.ACTION_VIEW,
                    Uri.parse("dndshare-preview://open/chars/new"),activity,MainActivity::class.java))
            }
            waitFor("Все источники")
            val before=saved()
            fun restrict() {
                text("Все источники").performTouchInput { click() }
                waitFor("Показывать прежние версии")
                ui.onNode(hasText("Все источники") and hasAnyAncestor(isDialog())).performClick()
                waitFor("Книга игрока")
                text("Книга игрока").performTouchInput { click() }
                waitFor("После применения будут сняты")
                for (value in listOf("Школа теней","Щит","Тент")) {
                    ui.onNodeWithText(value,substring=true,useUnmergedTree=true).assertExists()
                }
                assertEquals(before,saved())
            }
            restrict()
            ui.onNode(hasText("Отмена") and hasAnyAncestor(isDialog())).performClick()
            ui.waitUntil(5000) { !text("Книга игрока").isDisplayed() }
            assertEquals(before,saved())
            restrict()
            ui.onNodeWithText("Применить").assertIsEnabled().performClick()
            waitFor("Снято из-за недоступных источников")
            ui.waitUntil(8000) { saved()?.contains("contentSources")==true }
            val result=Json.parseToJsonElement(requireNotNull(saved())).jsonObject
            assertEquals("Мира",result["name"]?.jsonPrimitive?.content)
            assertEquals(Json.parseToJsonElement("""{"race":50,"charClass":51,"background":52}"""),result["selected"])
            val choices=result.getValue("choices").jsonObject
            assertEquals(Json.parseToJsonElement("""["1053"]"""),choices["cantrips"])
            assertTrue(choices["spells1"]?.jsonArray.isNullOrEmpty())
            assertEquals(Json.parseToJsonElement("""["2"]"""),choices["55|ability"])
            assertEquals(JsonPrimitive(805),result.getValue("cart").jsonArray.single().jsonObject["item_id"])
            assertEquals(JsonPrimitive(325),result.getValue("wealth").jsonObject["gold"])
            assertEquals(Json.parseToJsonElement("[1]"),result.getValue("contentSources").jsonObject["ids"])
            ui.activityRule.scenario.recreate()
            waitFor("PHB")
            assertEquals(result,Json.parseToJsonElement(requireNotNull(saved())))
        }
    }
}
