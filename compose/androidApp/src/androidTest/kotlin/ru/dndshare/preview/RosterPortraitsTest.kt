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
class RosterPortraitsTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun actionsShowOnlyEligibleMembers() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="roster-art")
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
        visible(hasText("Запас · 4")).performClick()
        visible(hasContentDescription("Выбрать всех в группе")).performClick()
        visible(hasContentDescription("Выбрано участников: 4")).assertExists()
        visible(hasText("Действия") and hasClickAction()).performClick()
        visible(hasText("Удалить NPC · 3") and hasContentDescription("Страж, Кристальный страж × 2")).assertIsDisplayed()
        visible(hasText("Со сцены · 1") and hasContentDescription("Страж")).assertIsDisplayed()
        visible(hasText("Добавить опыт · 1") and hasContentDescription("Аделина")).assertIsDisplayed()
        visible(hasText("На сцену · 3") and hasContentDescription("Кристальный страж × 2, Аделина")).assertIsDisplayed()
        visible(hasText("Сбросить выбор")).performClick()
        visible(hasContentDescription("Выбрано участников: 0")).assertExists()
    }
}
