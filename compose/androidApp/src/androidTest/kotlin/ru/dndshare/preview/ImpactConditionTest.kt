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
class ImpactConditionTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun confirmationIsBoundToEffectAndTargets() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="impact-condition")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        fun text(value:String) = ui.onAllNodesWithText(value,substring=true,useUnmergedTree=true)
        fun waitFor(value:String) {
            ui.waitUntil(20000) { text(value).fetchSemanticsNodes().isNotEmpty() }
        }
        waitFor("Аделина")
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/sessions/table?view=events"),current,MainActivity::class.java))
        }
        waitFor("Применить к целям")
        ui.onNodeWithText("Применить к целям").performScrollTo().performClick()
        fun click(value:String) {
            waitFor(value)
            ui.onNodeWithText(value,substring=true,useUnmergedTree=true).performScrollTo().performClick()
        }
        click("Провал · полный урон")
        click("Только урон")
        waitFor("Ожог")
        text("Старое название").assertCountEquals(0)
        text("При активации").assertCountEquals(0)
        ui.onNodeWithText("Ожог").performClick()
        waitFor("Цель в огне")
        ui.onNodeWithText("Применить · 1").assertIsNotEnabled()
        click("Условие выполнено")
        ui.onNodeWithText("Применить · 1").assertIsEnabled()
        click("Ожог")
        waitFor("Метка жара")
        ui.onNodeWithText("Метка жара").performClick()
        ui.onNodeWithText("Применить · 1").assertIsNotEnabled()
        click("Условие выполнено")
        click("Успех · половина урона")
        ui.onNodeWithText("Применить · 2").assertIsNotEnabled()
    }
}
