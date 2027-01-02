package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Use --catalogue-picker on the local fixture. No catalogue write is needed. */
@RunWith(AndroidJUnit4::class)
class CataloguePickerTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    private fun waitFor(text:String) {
        ui.waitUntil(15000) { ui.onAllNodesWithText(text,substring=true,ignoreCase=true,useUnmergedTree=true)
            .fetchSemanticsNodes().isNotEmpty() }
    }

    private fun open(path:String) {
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(path),current,MainActivity::class.java))
        }
    }

    @Test fun swipeFromCatalogueDetailRestoresFilteredList() {
        waitFor("Аделина")
        val nav=Navigation("/handbook/objects/5?sourceVersionId=1&q=Aurora")
        ui.runOnUiThread {
            val app=ui.activity.application as PreviewApplication
            val photos=ui.activity.photos
            ui.activity.setContent {
                Box(Modifier.width(390.dp)) { DndApp(app.client,app.platform,nav,engine=SheetEngine,photos=photos) }
            }
        }
        waitFor("Аврора")
        ui.onNodeWithText("Аврора").performClick()
        waitFor("Проверка выбора записи")
        val detail=ui.onNodeWithText("Проверка выбора записи",substring=true,useUnmergedTree=true)
        ui.onNodeWithContentDescription("Фильтры").assertDoesNotExist()
        ui.onNodeWithContentDescription("Источники").assertDoesNotExist()
        detail.performTouchInput { swipeRight(startX=width*.25f,endX=width*.9f) }
        waitFor("Аврора")
        ui.onNodeWithContentDescription("Фильтры").assertIsDisplayed()
        ui.onNodeWithContentDescription("Источники").assertIsDisplayed()
        ui.onNodeWithText("Проверка выбора записи",substring=true).assertDoesNotExist()
        ui.onNodeWithText("Буря").assertDoesNotExist()
    }

    @Test fun pickReferencesAndDictionaryInsideForm() {
        waitFor("Аделина")
        open("dndshare-preview://open/handbook/objects/8")
        waitFor("Полуэльф")
        ui.onNodeWithContentDescription("Добавить запись").performClick()
        waitFor("Связанная запись")
        ui.onNodeWithText("Связанная запись").performClick()
        waitFor("Аврора")
        ui.onNodeWithText("Аврора").performClick()
        waitFor("Проверка выбора записи")
        ui.onAllNodes(hasText("Выбрать") and isEnabled() and hasClickAction()).onLast().performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithContentDescription("Снять выбор · Связанная запись").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Языки").performClick()
        waitFor("Лесной")
        ui.onNodeWithText("Лесной").performClick()
        waitFor("Лесной ×")
        ui.onNodeWithText("Лесной ×").performClick()
        ui.onNodeWithText("Лесной ×").assertDoesNotExist()
        ui.onNodeWithText("Аврора").assertIsDisplayed()
        ui.onNodeWithContentDescription("Снять выбор · Связанная запись").performClick()
        ui.onNodeWithText("Аврора").assertDoesNotExist()
        ui.onNodeWithText("Новая запись").assertIsDisplayed()
    }
}
