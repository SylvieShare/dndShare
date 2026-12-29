package ru.dndshare.preview

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Fresh owner fixture on the phone viewport. No action should commit the expression. */
@RunWith(AndroidJUnit4::class)
class HealthDismissTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun dismissFromCalculatorBodyAndReopen() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="owner-health")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        val hero=ui.onAllNodesWithText("Аделина",useUnmergedTree=true).onFirst()
        ui.waitUntil(20000) { hero.isDisplayed() }
        hero.performTouchInput { click() }
        val heart=ui.onAllNodesWithContentDescription("Хиты 21 из 29, временные +2",useUnmergedTree=true).onFirst()
        val field=ui.onNodeWithContentDescription("Выражение",useUnmergedTree=true)
        fun input()=field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        val key=ui.onNode(hasText("8") and hasClickAction() and !hasSetTextAction())
        for (gesture in listOf(true,false)) {
            ui.waitUntil(15000) { heart.isDisplayed() }
            heart.performTouchInput { click() }
            ui.waitUntil(5000) { field.isDisplayed() }
            assertEquals("",input())
            key.performTouchInput { click() }
            assertEquals("8",input())
            if (gesture) {
                key.performTouchInput { swipe(center,center.copy(y=center.y+height*7f),durationMillis=145) }
            } else ui.onNodeWithText("Закрыть").performClick()
            ui.waitUntil(5000) { !field.isDisplayed() }
            heart.assertIsDisplayed()
        }
    }
}
