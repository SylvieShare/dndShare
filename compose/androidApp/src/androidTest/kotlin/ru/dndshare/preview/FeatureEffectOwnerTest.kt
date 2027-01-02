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
class FeatureEffectOwnerTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun combatSpendsOnlyTheSelectedCopyAndRecordsItsEffectOwner() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture") == "feature-effect-owner")
        check(ui.activity.packageName == "ru.dndshare.preview.smoke")
        ui.waitUntil(20000) { ui.onNodeWithText("Аделина").isDisplayed() }
        ui.runOnUiThread {
            val activity = ui.activity
            val uri = Uri.parse("dndshare-preview://open/char/hero?tab=combat")
            activity.startActivity(Intent(Intent.ACTION_VIEW, uri, activity, MainActivity::class.java))
        }

        fun row(label: String, substring: Boolean = false, inMenu: Boolean = false): SemanticsNodeInteraction {
            val text = hasText(label, substring=substring) and hasClickAction()
            val matches = ui.onAllNodes(if (inMenu) text and hasAnyAncestor(isPopup()) else text)
            ui.waitUntil(20000) { matches.fetchSemanticsNodes().isNotEmpty() }
            val node = matches.onFirst()
            if (!node.isDisplayed()) node.performScrollTo()
            return node
        }
        row("3 / 4 · Расход · 1", substring=true).performClick()
        row("Применить к предмету").performClick()
        row("Тестовая рапира", inMenu=true).performClick()
        row("2 / 4 · Расход · 1", substring=true).assertIsDisplayed()
        row("1 / 4 · Расход · 1", substring=true).assertIsDisplayed()
    }
}
