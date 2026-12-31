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
class WorldReferenceTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    private fun find(label:String):SemanticsNodeInteraction {
        val matches=ui.onAllNodesWithText(label,useUnmergedTree=true)
        ui.waitUntil(20000) { matches.fetchSemanticsNodes().isNotEmpty() }
        return matches.onFirst()
    }

    @Test fun creatureOpensInsideTheSession() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="world-reference")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        find("Аделина")
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/sessions/table?view=npcs&npc=54"),current,MainActivity::class.java))
        }
        val creature=find("Тролль")
        creature.performScrollTo().assertIsDisplayed()
        repeat(2) {
            creature.performTouchInput { click() }
            find("Связанная запись").assertIsDisplayed()
            find("Когти").performScrollTo().assertIsDisplayed()
            find("Назад").performTouchInput { click() }
            ui.waitUntil(8000) { ui.onAllNodesWithText("Связанная запись").fetchSemanticsNodes().isEmpty() }
            creature.assertIsDisplayed()
            find("Начальник караула")
        }
    }
}
