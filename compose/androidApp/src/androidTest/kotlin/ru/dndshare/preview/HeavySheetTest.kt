package ru.dndshare.preview

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/** Requires the isolated --heavy-sheet fixture. The test reorders two synthetic items. */
@RunWith(AndroidJUnit4::class)
class HeavySheetTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun text(label:String) = ui.onAllNodesWithText(label, useUnmergedTree = true).onFirst()
    private fun blade(index:Int) = text("Клинок $index\u00a0+" + ((index-1)%3+1))
    private fun waitFor(node:SemanticsNodeInteraction) {
        ui.waitUntil(30000) { node.isDisplayed() }
    }

    @Test fun longWeaponsAndSpellsKeepOrderAfterScroll() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="heavy-sheet")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        waitFor(text("Аделина"))
        text("Аделина").performTouchInput { click() }
        val save=ui.onNode(hasContentDescription("Спасбросок · Сила", substring = true) and hasClickAction())
        waitFor(save)
        val distance=save.fetchSemanticsNode().boundsInWindow.center.x*.8f
        save.performTouchInput { swipe(center,center.copy(x=center.x-distance),durationMillis=220) }
        waitFor(blade(1))
        blade(24).assertDoesNotExist()
        val list=ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex) and
            hasAnyDescendant(hasText("Клинок ",substring=true)),useUnmergedTree=true).onLast()
        ui.onAllNodesWithContentDescription("Свернуть",useUnmergedTree=true).onFirst().performTouchInput { click() }
        val collapsed=ui.onAllNodesWithContentDescription("Развернуть",useUnmergedTree=true).onFirst()
        waitFor(collapsed)
        list.performScrollToIndex(23)
        waitFor(blade(24))
        blade(1).assertDoesNotExist()
        text("БАЗОВЫЕ АТАКИ").performScrollTo().assertIsDisplayed()
        list.performScrollToIndex(0)
        waitFor(blade(1))
        collapsed.assertIsDisplayed()
        list.performScrollToIndex(10)
        waitFor(blade(11))
        val initialTop=blade(11).fetchSemanticsNode().boundsInWindow.top
        val delta=blade(12).fetchSemanticsNode().boundsInWindow.center.y -
            blade(11).fetchSemanticsNode().boundsInWindow.center.y
        assertTrue(delta>0f)
        blade(11).performTouchInput {
            down(center)
            advanceEventTime(750)
            moveBy(center.copy(x=0f,y=delta*.3f),delayMillis=50)
            moveBy(center.copy(x=0f,y=delta*.7f),delayMillis=60)
            up()
        }
        ui.waitUntil(8000) {
            blade(12).isDisplayed() && blade(11).isDisplayed() &&
                blade(12).fetchSemanticsNode().boundsInWindow.top < blade(11).fetchSemanticsNode().boundsInWindow.top
        }
        assertEquals(initialTop,blade(12).fetchSemanticsNode().boundsInWindow.top,1f)
        list.performScrollToIndex(0)
        waitFor(blade(1))
        collapsed.assertIsDisplayed()
        val handle=blade(1)
        handle.performTouchInput { swipe(center,center.copy(x=center.x-distance),durationMillis=220) }
        waitFor(text("ЯЧЕЙКИ ЗАКЛИНАНИЙ"))
        val book=ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex) and
            hasAnyDescendant(hasText("ЯЧЕЙКИ ЗАКЛИНАНИЙ")),useUnmergedTree=true).onLast()
        text("Огонь 40").assertDoesNotExist()
        book.performScrollToIndex(3)
        waitFor(text("Огонь 1"))
        val rows=ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex) and
            hasAnyDescendant(hasText("Огонь ",substring=true)),useUnmergedTree=true).onLast()
        fun spellPosition(label:String) = text(label).fetchSemanticsNode().boundsInWindow.center
        val spellDelta=spellPosition("Огонь 2") - spellPosition("Огонь 1")
        val sameRow=abs(spellDelta.y)<1f
        fun orderPosition(position:Offset) = if (sameRow) position.x else position.y
        assertTrue("Second spell must follow the first: $spellDelta",orderPosition(spellDelta)>0f)
        text("Огонь 1").performTouchInput {
            down(center)
            advanceEventTime(750)
            moveBy(spellDelta*.3f,delayMillis=50)
            moveBy(spellDelta*.7f,delayMillis=60)
            up()
        }
        ui.waitUntil(8000) {
            orderPosition(spellPosition("Огонь 2")) < orderPosition(spellPosition("Огонь 1"))
        }
        rows.performScrollToNode(hasText("Огонь 40"))
        waitFor(text("Огонь 40"))
        text("Огонь 1").assertDoesNotExist()
        rows.performScrollToIndex(0)
        book.performScrollToIndex(3)
        waitFor(text("Огонь 2"))
        waitFor(text("Огонь 1"))
        assertTrue(orderPosition(spellPosition("Огонь 2")) < orderPosition(spellPosition("Огонь 1")))
    }
}
