package ru.dndshare.preview

import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Only the system file chooser is substituted. Multipart requests go through the Android adapter. */
@RunWith(AndroidJUnit4::class)
class DictionarySvgTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    private fun waitFor(matcher:SemanticsMatcher) {
        ui.waitUntil(15000) { ui.onAllNodes(matcher,useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun createAndRemoveIcon() {
        waitFor(hasText("Аделина",substring=true))
        val nav=Navigation("/handbook/dictionary/1")
        ui.runOnUiThread {
            val app=ui.activity.application as PreviewApplication
            val picker=object:PhotoPicker by ui.activity.photos {
                override suspend fun pickSvg()="""<svg viewBox="0 0 24 24"><circle cx="12" cy="12" r="8"/></svg>"""
            }
            ui.activity.setContent { DndApp(app.client,app.platform,nav,engine=SheetEngine,photos=picker) }
        }
        waitFor(hasContentDescription("Добавить значение"))
        ui.onNodeWithContentDescription("Добавить значение").performClick()
        waitFor(hasText("Новое значение"))
        ui.onAllNodes(hasSetTextAction() and hasAnyAncestor(isDialog())).onFirst().performTextInput("Moon")
        ui.onNodeWithText("SVG").performClick()
        waitFor(hasContentDescription("Убрать SVG"))
        ui.onNodeWithText("Сохранить").performClick()
        ui.waitUntil(15000) { nav.current=="/handbook/dictionary/1/88" }
        waitFor(hasContentDescription("Moon"))
        ui.onNodeWithContentDescription("Действия со значением").performClick()
        waitFor(hasText("Изменить"))
        ui.onNodeWithText("Изменить").performClick()
        waitFor(hasContentDescription("Убрать SVG"))
        ui.onNodeWithContentDescription("Убрать SVG").performClick()
        ui.onNodeWithText("Сохранить").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("Сохранить").fetchSemanticsNodes().isEmpty() }
        waitFor(hasText("Moon"))
        ui.onAllNodesWithContentDescription("Moon").assertCountEquals(0)
    }
}
