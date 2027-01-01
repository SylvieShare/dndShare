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
class SheetSourceSettingsTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun selectSourcesAndKeepSettingsOnReopen() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture") == "source-settings")
        check(ui.activity.packageName == "ru.dndshare.preview.smoke")
        fun visible(matcher: SemanticsMatcher): SemanticsNodeInteraction {
            val node = ui.onAllNodes(matcher, useUnmergedTree = true).onFirst()
            ui.waitUntil(15000) { node.isDisplayed() }
            return node
        }
        visible(hasText("Аделина")).performTouchInput { click() }
        visible(hasText("Атлетика"))
        fun openSources() {
            visible(hasContentDescription("Настройки листа")).performTouchInput { click() }
            visible(hasText("Источники персонажа")).performTouchInput { click() }
            visible(hasText("Все источники"))
        }
        openSources()
        visible(hasText("Все источники")).performTouchInput { click() }
        visible(hasText("Книга мастера")).performTouchInput { click() }
        visible(hasText("Показывать прежние версии")).performTouchInput { click() }
        visible(hasText("Сохранить")).performTouchInput { click() }
        ui.waitUntil(15000) { ui.onAllNodesWithText("Сохранить").fetchSemanticsNodes().isEmpty() }
        openSources()
        visible(hasText("Книги · 1"))
        visible(hasText("Отмена")).performTouchInput { click() }
    }
}
