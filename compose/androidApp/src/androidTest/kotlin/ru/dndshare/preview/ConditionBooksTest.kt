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
class ConditionBooksTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun filterDoesNotDropSelectedEffectsOrWriteOnCancel() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture") == "condition-books")
        check(ui.activity.packageName == "ru.dndshare.preview.smoke")
        fun visible(matcher: SemanticsMatcher): SemanticsNodeInteraction {
            val node = ui.onAllNodes(matcher, useUnmergedTree = true).onFirst()
            ui.waitUntil(15000) { node.isDisplayed() }
            return node
        }
        visible(hasText("Аделина")).performTouchInput { click() }
        visible(hasText("Атлетика"))
        visible(hasText("состояние", substring = true, ignoreCase = true) or hasText("Сост.")).performTouchInput { click() }
        visible(hasText("Нейтральный · До ручного снятия"))
        visible(hasText("След")).performTouchInput { click() }
        visible(hasText("Источники")).performTouchInput { click() }
        visible(hasText("Книга игрока")).performTouchInput { click() }
        visible(hasText("Источники · 1"))
        ui.onAllNodes(hasText("След"), useUnmergedTree = true).assertCountEquals(0)
        visible(hasText("Покров")).performTouchInput { click() }
        visible(hasText("Сбросить источники")).performTouchInput { click() }
        visible(hasText("След"))
        visible(hasText("2") and hasAnyAncestor(hasAnyDescendant(hasText("Выбрано"))))
        visible(hasText("Отмена")).performTouchInput { click() }
    }
}
