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
class ManualActionTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun createTimedActionCancelADraftAndChangeItsType() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture") == "manual-action")
        check(ui.activity.packageName == "ru.dndshare.preview.smoke")
        fun visible(matcher: SemanticsMatcher, unmerged: Boolean = false): SemanticsNodeInteraction {
            val node = ui.onAllNodes(matcher, useUnmergedTree = unmerged).onFirst()
            ui.waitUntil(20000) { node.isDisplayed() }
            return node
        }
        fun tap(label: String) = visible(hasText(label) and hasClickAction()).performClick()
        fun icon(label: String) = visible(hasContentDescription(label) and hasClickAction()).performClick()
        fun enter(label: String, value: String) {
            val fields = ui.onAllNodes(hasContentDescription(label) and hasSetTextAction(), useUnmergedTree = true)
            ui.waitUntil(20000) { fields.fetchSemanticsNodes().isNotEmpty() }
            val field = fields.onFirst()
            if (!field.isDisplayed()) field.performScrollTo()
            field.performTextReplacement(value)
        }

        visible(hasText("Аделина"))
        ui.runOnUiThread {
            val activity = ui.activity
            activity.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/char/hero?tab=abilities"), activity, MainActivity::class.java))
        }

        icon("Своё действие")
        enter("Название","Подготовить ритуал")
        tap("Тип")
        tap("Требует времени")
        enter("Количество времени","10")
        enter("Условия","Свободная рука\nКомпоненты")
        tap("Сохранить")
        visible(hasText("10 мин."))
        visible(hasText("Компоненты"))

        icon("Изменить Подготовить ритуал")
        enter("Количество времени","20")
        tap("Отмена")
        visible(hasText("10 мин."))

        icon("Изменить Подготовить ритуал")
        tap("Тип")
        tap("Реакция")
        tap("Сохранить")
        ui.waitUntil(20000) { ui.onAllNodesWithText("10 мин.",useUnmergedTree=true).fetchSemanticsNodes().isEmpty() }
        visible(hasText("Подготовить ритуал"))
        visible(hasText("Компоненты"))
    }
}
