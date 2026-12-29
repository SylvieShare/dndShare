package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RedRoleTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    private fun reveal(text:String):SemanticsNodeInteraction {
        val nodes=ui.onAllNodesWithText(text,useUnmergedTree=true)
        ui.waitUntil(15000) { nodes.fetchSemanticsNodes().isNotEmpty() }
        return nodes.onFirst().performScrollTo().assertIsDisplayed()
    }

    @Test fun injuryCanBeRolledAndTreatedWithoutPayingHitPointsTwice() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="red-checks")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        ui.waitUntil(20000) { ui.onAllNodesWithText("Астра").fetchSemanticsNodes().isNotEmpty() }
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/char/runner?tab=combat"),current,MainActivity::class.java))
        }
        reveal("Голова · 2d6").performTouchInput { click() }
        ui.onNodeWithText("Травма головы").assertIsDisplayed()
        ui.onNodeWithText("Потратить удачу").assertDoesNotExist()
        ui.onNodeWithText("Модификатор").assertDoesNotExist()
        ui.onNodeWithText("Бросить").performClick()
        reveal("Вылечена")
        ui.activityRule.scenario.recreate()
        reveal("Инородное тело (голова)")
        reveal("Вылечена").performTouchInput { click() }
        reveal("Подтвердить").performTouchInput { click() }
        reveal("Нет критических травм.")
        reveal("40")
    }

    @Test fun recipeBlocksRankLossUntilThePlayerRemovesIt() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="red-roles")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        ui.waitUntil(20000) { ui.onAllNodesWithText("Астра").fetchSemanticsNodes().isNotEmpty() }
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/char/role-medtech?tab=roles"),current,MainActivity::class.java))
        }
        reveal("Фармацевтика")
        val reduce=ui.onNodeWithContentDescription("Фармацевтика −1")
        reduce.assertIsNotEnabled()
        reveal("Изготовить · 200 €$").performTouchInput { click() }
        ui.waitUntil(10000) { ui.onAllNodesWithText("Изготовление · Антибиотик").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Отмена").performClick()
        reveal("Убрать рецепт").performTouchInput { click() }
        reveal("Фармацевтика")
        ui.waitUntil(10000) { ui.onAllNodes(hasContentDescription("Фармацевтика −1") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        reduce.performClick()
        reveal("Осталось очков · 1 из 4")
        ui.activityRule.scenario.recreate()
        reveal("Осталось очков · 1 из 4")
        reveal("Изученные рецепты")
        ui.onNodeWithText("0 / 0",useUnmergedTree=true).assertIsDisplayed()
        ui.onNodeWithText("Изготовить · 200 €$").assertDoesNotExist()
    }
}
