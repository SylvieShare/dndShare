package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** --wizard-flow --wizard-rollup, synthetic account 7 and disposable smoke data only. */
@RunWith(AndroidJUnit4::class)
class WizardOpeningTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun text(label:String)=ui.onAllNodesWithText(label,useUnmergedTree=true).onFirst()
    private fun visible(node:SemanticsNodeInteraction) {
        ui.waitUntil(20000) { node.isDisplayed() }
    }

    @Test fun projectedFirstLevelAfterPreviewAndSave() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="wizard-rollup")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        visible(text("Аделина"))
        AndroidStorage(ui.activity).use { storage ->
            val key="account:7:wizard:1"
            val seed="""{"editionId":1,"version":"2014","name":"Мира","step":5,
                "selected":{"race":50,"charClass":51,"background":52},
                "assignments":{"STR":0,"DEX":1,"CON":2,"INT":3,"WIS":4,"CHA":5},
                "buyEquipment":true,"wealth":{"classKey":"bard","gold":125,"multiplier":10,"rolls":[]},
                "cart":[{"item_id":9805,"count":1,"params":{}}]}"""
            assertTrue(runBlocking { storage.replace(key,null,seed) })
            ui.runOnUiThread {
                val activity=ui.activity
                activity.startActivity(Intent(Intent.ACTION_VIEW,
                    Uri.parse("dndshare-preview://open/chars/new"),activity,MainActivity::class.java))
            }
            fun inspect() {
                visible(ui.onAllNodesWithContentDescription("Хиты 10 из 10",useUnmergedTree=true).onFirst())
                visible(text("35"))
                for (score in listOf(15,14,13,12,10,8)) text("($score)").assertExists()
                ui.onNodeWithContentDescription("Способности").performClick()
                visible(text("ЗАЩИТЫ"))
                visible(ui.onAllNodesWithText("Холод",substring=true,useUnmergedTree=true).onFirst())
            }
            visible(text("Предпросмотр"))
            text("Предпросмотр").performTouchInput { click() }
            inspect()
            androidx.test.espresso.Espresso.pressBack()
            visible(text("Создать"))
            assertNotNull(runBlocking { storage.read(key) })
            text("Создать").performTouchInput { click() }
            inspect()
            ui.waitUntil(5000) { runBlocking { storage.read(key) }==null }
            ui.activityRule.scenario.recreate()
            visible(ui.onAllNodesWithContentDescription("Хиты 10 из 10",useUnmergedTree=true).onFirst())
            visible(text("35"))
        }
    }
}
