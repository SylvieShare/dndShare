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
class ParticipantDefensesTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun sameGoValuesInPartyAndEncounter() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="participant-defenses")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        ui.waitUntil(20000) { ui.onAllNodesWithText("Аделина").fetchSemanticsNodes().isNotEmpty() }
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/sessions/table?view=combat"),current,MainActivity::class.java))
        }
        fun present(matcher:SemanticsMatcher):SemanticsNodeInteraction {
            ui.waitUntil(16000) { ui.onAllNodes(matcher,useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty() }
            return ui.onAllNodes(matcher,useUnmergedTree=true).onFirst()
        }
        fun indicators(ac:Int,perception:Int)=present(hasContentDescription(
            "Класс доспеха $ac, Внимание $perception, Расследование 19"))
        present(hasText("Запас",substring=true)).performClick()
        indicators(18,16).performScrollTo().assertIsDisplayed()
        present(hasContentDescription("Партия и статус сессии")).performClick()
        present(hasText("Участники · 2"))
        indicators(18,16).performScrollTo().performClick()
        present(hasText("Кольчуга")).assertIsDisplayed()
        present(hasText("Щит")).assertIsDisplayed()
        present(hasText("10 +6")).assertIsDisplayed()
        present(hasText("10 +9")).assertIsDisplayed()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        ui.waitUntil(5000) { ui.onAllNodesWithText("КД и пассивные показатели").fetchSemanticsNodes().isEmpty() }
        present(hasText("Руна")).performScrollTo()
        indicators(12,26).performScrollTo().performClick()
        present(hasText("10 +11 + 5 (преимущество)")).assertIsDisplayed()
    }
}
