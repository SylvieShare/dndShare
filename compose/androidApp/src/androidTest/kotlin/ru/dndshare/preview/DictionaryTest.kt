package ru.dndshare.preview

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** --dictionary --signed-in without --curator. ADMIN alone cannot edit a shared word. */
@RunWith(AndroidJUnit4::class)
class DictionaryTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    private fun waitFor(label:String) {
        ui.waitUntil(15000) { ui.onAllNodesWithText(label,substring=true,ignoreCase=true,useUnmergedTree=true)
            .fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun systemBackFromRestoredDirectLinkClosesOnlyTheWord() {
        waitFor("Аделина")
        ui.runOnUiThread {
            val current=ui.activity
            val address=android.net.Uri.parse("https://dndshare.ru/handbook/dictionary?type=1&item=28")
            current.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,address,current,MainActivity::class.java))
        }
        waitFor("Язык лесных народов")
        ui.activityRule.scenario.recreate()
        waitFor("Язык лесных народов")
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("Общий")
        ui.onNodeWithText("Язык лесных народов",substring=true,useUnmergedTree=true).assertDoesNotExist()
        ui.onNodeWithText("Лесной").assertIsDisplayed()
    }

    @Test fun oldLinkSearchAndSwipeRespectSharedOwnership() {
        waitFor("Аделина")
        val nav=Navigation("/handbook/dictionary?type=1&item=28")
        ui.runOnUiThread {
            val app=ui.activity.application as PreviewApplication
            val photos=ui.activity.photos
            ui.activity.setContent {
                Box(Modifier.width(390.dp)) { DndApp(app.client,app.platform,nav,engine=SheetEngine,photos=photos) }
            }
        }
        waitFor("Язык лесных народов")
        ui.onNodeWithContentDescription("Действия со значением").assertDoesNotExist()
        ui.onNodeWithText("Язык лесных народов",substring=true,useUnmergedTree=true)
            .performTouchInput { swipeRight(startX=width*.22f,endX=width*.93f) }
        waitFor("Общий")
        ui.runOnIdle { assertEquals("/handbook/dictionary/1",nav.current) }
        ui.onNode(hasSetTextAction()).performTextInput("sylvan")
        ui.onNodeWithText("Общий").assertDoesNotExist()
        ui.onNodeWithText("Лесной").performClick()
        waitFor("Язык лесных народов")
        ui.runOnIdle { assertEquals("/handbook/dictionary/1/28",nav.current) }
        ui.runOnUiThread { nav.back() }
        ui.waitUntil(5000) { ui.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Общий").assertDoesNotExist()
        ui.onNodeWithText("Лесной").assertIsDisplayed()
    }
}
