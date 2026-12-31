package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CombatRoutesTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun combatAndReferenceSurviveRecreation() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="combat-routes")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        fun waitFor(label:String){
            ui.waitUntil(20000) { ui.onAllNodesWithText(label,substring=true).onFirst().isDisplayed() }
        }
        waitFor("Аделина")
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/char/hero?tab=basic-actions"),current,MainActivity::class.java))
        }
        waitFor("Твой ход")
        ui.onNodeWithText("К действиям",substring=true).performClick()
        waitFor("Рукопашный удар")
        ui.activityRule.scenario.recreate()
        waitFor("Рукопашный удар")
        ui.onNodeWithText(" Памятка").performClick()
        waitFor("Твой ход")
        ui.activityRule.scenario.recreate()
        waitFor("Твой ход")
    }
}
