package ru.dndshare.preview

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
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
class SheetPartyTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    private fun visible(matcher:SemanticsMatcher):SemanticsNodeInteraction {
        val node=ui.onAllNodes(matcher,useUnmergedTree=true).onFirst()
        ui.waitUntil(20000) { node.isDisplayed() }
        return node
    }

    @Test fun openPlayerMenuAndSessionAfterRecreation() {
        val kind=InstrumentationRegistry.getArguments().getString("fixture")
        assumeTrue(kind in listOf("party-dnd","party-v20","party-red"))
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        val name=when(kind) {
            "party-red" -> "Астра"
            "party-v20" -> "Агата"
            else -> "Аделина"
        }
        visible(hasText(name,substring=true))
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/char/hero?session=table"),current,MainActivity::class.java))
        }
        val party=hasContentDescription("Игроки и события",substring=true)
        visible(party)
        ui.activityRule.scenario.recreate()
        visible(party)
        if(InstrumentationRegistry.getArguments().getString("rotate")=="true"){
            val previous=ui.activity.requestedOrientation
            fun turn(request:Int,expected:Int) {
                ui.activityRule.scenario.onActivity { it.requestedOrientation=request }
                ui.waitUntil(20000) { ui.activity.resources.configuration.orientation==expected }
                visible(hasText(name,substring=true))
                visible(hasContentDescription("Настройки листа"))
                visible(party)
            }
            try {
                turn(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,Configuration.ORIENTATION_LANDSCAPE)
                turn(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,Configuration.ORIENTATION_PORTRAIT)
            } finally {
                ui.activityRule.scenario.onActivity { it.requestedOrientation=previous }
            }
        }
        visible(party).performTouchInput { click() }
        visible(hasText("Мира",substring=true))
        visible(hasText("Написать"))
        visible(hasText("Игра"))
        ui.onAllNodesWithText("Лист",useUnmergedTree=true).assertCountEquals(0)
        if(kind!="party-dnd")ui.onAllNodesWithText("Передать мастеру",useUnmergedTree=true).assertCountEquals(0)
        visible(hasText("К сессии")).performTouchInput { click() }
        visible(hasText("Маяк на скалах",substring=true))
        ui.waitUntil(20000) { ui.onAllNodes(party,useUnmergedTree=true).fetchSemanticsNodes().isEmpty() }
    }
}
