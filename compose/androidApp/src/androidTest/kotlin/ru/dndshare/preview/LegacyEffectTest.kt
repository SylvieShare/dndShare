package ru.dndshare.preview

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LegacyEffectTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun removeOnlyTheSelectedImportedEffect() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture") == "legacy-effect")
        check(ui.activity.packageName == "ru.dndshare.preview.smoke")
        fun visible(matcher: SemanticsMatcher, unmerged: Boolean = true): SemanticsNodeInteraction {
            val node = ui.onAllNodes(matcher, useUnmergedTree = unmerged).onFirst()
            ui.waitUntil(20000) { node.isDisplayed() }
            return node
        }
        fun tap(label: String) = visible(hasText(label) and hasClickAction(), unmerged = false).performClick()
        visible(hasText("Аделина")).performTouchInput { click() }
        visible(hasText("Атлетика"))
        visible((hasText("Состояния") or hasText("Сост.")) and hasClickAction(), unmerged = false).performClick()
        visible(hasText("Активно"))
        tap("След первой печати")
        tap("Снять эффект")
        visible(hasText("Снять этот экземпляр эффекта?"))
        tap("Снять эффект")
        val removed = ui.onAllNodesWithText("След первой печати", useUnmergedTree = true)
        ui.waitUntil(20000) { removed.fetchSemanticsNodes().isEmpty() }
        visible(hasText("След второй печати"))
    }
}
