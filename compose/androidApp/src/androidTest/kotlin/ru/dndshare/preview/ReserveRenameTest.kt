package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReserveRenameTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun renameWithImeThenCancelAndRemove() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="reserves")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        fun visible(matcher:SemanticsMatcher):SemanticsNodeInteraction {
            ui.waitUntil(16000) { ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
            return ui.onAllNodes(matcher).onFirst()
        }
        visible(hasText("Аделина"))
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/sessions/table?view=combat"),current,MainActivity::class.java))
        }
        visible(hasText("Запас · 2")).performClick()
        ui.onAllNodesWithContentDescription("Переименовать запас").assertCountEquals(0)
        visible(hasText("Стая")).performClick()
        visible(hasContentDescription("Переименовать запас")).performClick()
        visible(hasSetTextAction()).performTextReplacement("Лес")
        visible(hasSetTextAction()).performImeAction()
        visible(hasText("Лес") and hasClickAction()).assertExists()
        visible(hasText("Волк")).assertExists()
        visible(hasContentDescription("Переименовать запас") and isEnabled()).performClick()
        visible(hasSetTextAction()).performTextReplacement("Отменить")
        visible(hasContentDescription("Отменить переименование")).performClick()
        visible(hasText("Лес") and hasClickAction()).assertExists()
        visible(hasContentDescription("Создать запас") and isEnabled()).performClick()
        visible(hasSetTextAction() and hasText("Запас 2")).performTextReplacement("Берег")
        visible(hasContentDescription("Сохранить название") and isEnabled()).performClick()
        visible(hasText("Берег") and hasClickAction()).assertExists()
        visible(hasText("Лес") and hasClickAction()).performClick()
        visible(hasContentDescription("Удалить вкладку") and isEnabled()).performClick()
        visible(hasText("Удалить вкладку") and hasClickAction()).performClick()
        visible(hasText("Запас · 3")).assertExists()
        visible(hasText("Волк")).assertExists()
        ui.onAllNodesWithText("Лес").assertCountEquals(0)
    }
}
