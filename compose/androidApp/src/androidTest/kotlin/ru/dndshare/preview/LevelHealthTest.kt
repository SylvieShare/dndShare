package ru.dndshare.preview

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LevelHealthTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun effectiveMaximumMatchesConfirmationAndRestoredSheet() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture") == "level-health")
        check(ui.activity.packageName == "ru.dndshare.preview.smoke")
        fun visible(matcher: SemanticsMatcher): SemanticsNodeInteraction {
            val node = ui.onAllNodes(matcher, useUnmergedTree = true).onFirst()
            ui.waitUntil(20000) { node.isDisplayed() }
            return node
        }
        visible(hasText("Аделина")).performTouchInput { click() }
        visible(hasContentDescription("Хиты 37 из 37, временные +2"))
        visible(hasContentDescription("Настройки листа")).performTouchInput { click() }
        visible(hasText("Повысить уровень")).performTouchInput { click() }
        visible(hasText("Вручную")).performTouchInput { click() }
        visible(hasSetTextAction()).performTextReplacement("9")
        visible(hasText("Максимум 37 → 48"))
        ui.activityRule.scenario.recreate()
        visible(hasText("Максимум 37 → 48"))
        visible(hasSetTextAction()).assertTextEquals("9")
        visible(hasText("Повысить уровень")).performTouchInput { click() }
        val health = hasContentDescription("Хиты 46 из 48, временные +2")
        visible(health)
        ui.activityRule.scenario.recreate()
        visible(health)
    }
}
