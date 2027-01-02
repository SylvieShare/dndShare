package ru.dndshare.preview

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun edgeOnlyAndBackPreserveTheCurrentSheet() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="drawer")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        fun visible(matcher:SemanticsMatcher):SemanticsNodeInteraction {
            ui.waitUntil(16000) { ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
            return ui.onAllNodes(matcher).onFirst()
        }
        fun drag(from:Float,to:Float) {
            ui.onRoot().performTouchInput { swipe(Offset(from,475f),Offset(to,475f),durationMillis=275) }
            ui.waitForIdle()
        }
        val close=hasContentDescription("Закрыть меню")
        val save=hasContentDescription("Спасбросок · Сила", substring = true) and hasClickAction()
        fun closed() {
            ui.waitUntil(6000) { ui.onAllNodes(close).fetchSemanticsNodes().isEmpty() }
        }
        visible(hasText("Аделина"))
        closed()
        visible(hasContentDescription("Открыть меню")).performClick()
        visible(close).assertIsDisplayed()
        androidx.test.espresso.Espresso.pressBack()
        closed()
        visible(hasText("Аделина")).performTouchInput { click() }
        visible(save)
        drag(345f,45f)
        visible(hasText("БАЗОВЫЕ АТАКИ")).assertIsDisplayed()
        closed()
        drag(6f,37f)
        closed()
        drag(6f,276f)
        visible(close).assertIsDisplayed().performClick()
        closed()
        visible(hasText("БАЗОВЫЕ АТАКИ")).assertIsDisplayed()
        drag(42f,342f)
        visible(save).assertIsDisplayed()
        closed()
    }
}
