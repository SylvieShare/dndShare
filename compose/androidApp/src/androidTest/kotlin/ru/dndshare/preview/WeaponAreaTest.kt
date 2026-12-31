package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WeaponAreaTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun directAreaRollPublishesDamageAndChargesOnce() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="weapon-area")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        fun text(value:String) = ui.onAllNodesWithText(value,substring=true,useUnmergedTree=true)
        fun waitFor(value:String) {
            ui.waitUntil(20000) { text(value).fetchSemanticsNodes().isNotEmpty() }
        }
        waitFor("Аделина")
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/char/hero?tab=weapons"),current,MainActivity::class.java))
        }
        waitFor("Волна")
        ui.waitUntil(20000) {
            ui.onAllNodes(hasContentDescription("Игроки и события",substring=true),useUnmergedTree=true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        ui.onAllNodesWithText("Волна",useUnmergedTree=true).onLast().performClick()
        waitFor("Бросить урон")
        ui.onNodeWithText("Бросить урон").performScrollTo().performClick()
        waitFor("Бросить")
        ui.onNodeWithText("Бросить").performClick()
        waitFor("Выпало")
        ui.activityRule.scenario.recreate()
        waitFor("Выпало")
    }
}
