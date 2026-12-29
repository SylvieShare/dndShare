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
class ImpactReplayTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun previousReceiptDoesNotReplaceNewerHealth() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="impact-replay")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        fun find(matcher:SemanticsMatcher):SemanticsNodeInteraction {
            ui.waitUntil(16000) { ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
            return ui.onAllNodes(matcher).onFirst()
        }
        fun tap(label:String)=find(hasText(label) and hasClickAction()).performClick()
        find(hasText("Аделина"))
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/sessions/table?view=combat"),current,MainActivity::class.java))
        }
        fun reserve()=find(hasText("Запас · 2")).performClick()
        reserve()
        find(hasContentDescription("Выбрать всех в группе")).performClick()
        tap("Действия")
        tap("Нанести урон · 2")
        tap("8")
        tap("Нанести урон")
        find(hasText("Проверить применение"))
        ui.activityRule.scenario.recreate()
        tap("Проверить применение")
        find(hasText("Хиты и броня на момент удара",substring=true))
        find(hasText("15 / 29")).assertExists()
        tap("Закрыть")
        ui.waitForIdle()
        if (ui.onAllNodesWithText("11 / 29").fetchSemanticsNodes().isEmpty()) reserve()
        find(hasText("11 / 29")).assertExists()
        ui.onAllNodesWithText("15 / 29").assertCountEquals(0)
    }
}
