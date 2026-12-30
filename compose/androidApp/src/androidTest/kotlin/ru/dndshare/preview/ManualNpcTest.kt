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
class ManualNpcTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun groupVitalsFollowZone() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="group-vitals")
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
        visible(hasContentDescription("Выбрать всех в группе")).performClick()
        visible(hasText("Действия") and hasClickAction()).performClick()
        visible(hasText("Нанести урон · 2")).performClick()
        visible(hasText("Тело · 9 SP") and hasText("27 / 40")).assertIsDisplayed()
        visible(hasText("Тело · 5 SP") and hasText("12 / 12")).assertIsDisplayed()
        visible(hasText("Голова") and hasClickAction()).performClick()
        visible(hasText("Голова · 6 SP") and hasText("27 / 40")).assertIsDisplayed()
        visible(hasText("Голова · 3 SP") and hasText("12 / 12")).assertIsDisplayed()
        visible(hasText("Урон · 2")).assertExists()
    }

    @Test fun createInReserve() {
        val fixture=InstrumentationRegistry.getArguments().getString("fixture")
        assumeTrue(fixture=="npc-red" || fixture=="npc-dnd")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        ui.waitUntil(20000) { ui.onAllNodesWithText("Аделина").fetchSemanticsNodes().isNotEmpty() }
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/sessions/table?view=combat"),current,MainActivity::class.java))
        }
        fun visible(matcher:SemanticsMatcher):SemanticsNodeInteraction {
            ui.waitUntil(16000) { ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
            return ui.onAllNodes(matcher).onFirst()
        }
        visible(hasText("Добавить NPC")).performClick()
        val red=fixture=="npc-red"
        visible(hasText(if (red) "REF" else "Класс доспеха"))
        val fields=ui.onAllNodes(hasSetTextAction() and hasAnyAncestor(isDialog()))
        fun fill(index:Int,value:String) { fields[index].performScrollTo().performTextReplacement(value) }
        fill(0,"Смотритель")
        fill(1,"8")
        fill(2,"23")
        fill(3,if (red) "11" else "16")
        if (red) fill(4,"7")
        fields.onLast().performScrollTo().performTextReplacement("На переправе")
        visible(hasText("Добавить")).assertIsEnabled().performClick()
        visible(hasText("Смотритель")).performScrollTo().assertIsDisplayed()
        visible(hasText("8 / 23")).assertExists()
        if (red) visible(hasText("SP тела 11 · головы 7")).assertExists()
        else visible(hasContentDescription("Класс доспеха 16")).assertExists()
        ui.onNodeWithText("Смотритель",useUnmergedTree=true).performTouchInput { click() }
        ui.waitForIdle()
        visible(hasText("Открыть карточку")).performClick()
        val description=visible(hasText("На переправе"))
        if (!description.isDisplayed()) description.performScrollTo()
        description.assertIsDisplayed()
        visible(hasText("Закрыть") and hasClickAction()).performClick()
        ui.waitForIdle()
        visible(hasText("8 / 23") and hasClickAction()).performClick()
        if (!red) {
            visible(hasText("Временные")).assertExists()
            return
        }
        visible(hasText("Тело") and hasClickAction()).performClick()
        visible(hasText("Голова ×2") and hasClickAction()).performClick()
        visible(hasText("Половина") and hasClickAction()).performClick()
        visible(hasText("Голова ×2") and hasText("4 SP")).performClick()
        visible(hasText("6") and hasClickAction()).performClick()
        visible(hasText("→ 4 HP · 6 SP")).assertExists()
        ui.onAllNodesWithText("Временные").assertCountEquals(0)
        visible(hasText("Изменить значения")).performClick()
        visible(hasText("Максимум хитов",ignoreCase=true)).assertExists()
        ui.onAllNodesWithText("Временные хиты",ignoreCase=true).assertCountEquals(0)
    }
}
