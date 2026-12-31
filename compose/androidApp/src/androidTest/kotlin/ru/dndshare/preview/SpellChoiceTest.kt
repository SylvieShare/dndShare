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
class SpellChoiceTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun pendingChoiceSurvivesDismissalAndLeadsToChronicle() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="spell-choice")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        fun text(value:String) = ui.onAllNodesWithText(value,substring=true,useUnmergedTree=true)
        fun waitFor(value:String) {
            ui.waitUntil(20000) { text(value).fetchSemanticsNodes().isNotEmpty() }
        }
        waitFor("Аделина")
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/char/hero?session=table"),current,MainActivity::class.java))
        }
        waitFor("Выберите тип урона")
        val party=hasContentDescription("Игроки и события · 1")
        ui.onNode(party,useUnmergedTree=true).performTouchInput { click() }
        waitFor("Выбрать тип урона в хронике")
        ui.onNodeWithText("Выбрать тип урона в хронике",useUnmergedTree=true).performTouchInput { click() }
        waitFor("Тип урона")
        ui.onNodeWithText("Тип урона",useUnmergedTree=true).assertIsDisplayed()
        text("Выберите тип урона").assertCountEquals(0)
    }
}
