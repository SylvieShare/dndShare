package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Authenticated reader viewing a different owner's public character without a GM session. */
@RunWith(AndroidJUnit4::class)
class PublicHealthTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun capture(name:String) {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val out=checkNotNull(instrumentation.targetContext.getExternalFilesDir(null))
        val image=checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            out.resolve("health-$name.png").outputStream().use {
                check(image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))
            }
        } finally { image.recycle() }
    }

    @Test fun heartOpensReadOnlyHealthAndHistory() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="master-sheet")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        fun waitFor(label:String) = ui.waitUntil(20000) {
            ui.onAllNodesWithText(label, useUnmergedTree=true).onFirst().isDisplayed()
        }
        // A public sheet belongs to another account. Open its link, not an owner-list row.
        ui.runOnUiThread {
            val activity = ui.activity
            activity.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/char/hero"),activity,MainActivity::class.java))
        }
        waitFor("Режим просмотра")
        val phase=InstrumentationRegistry.getArguments().getString("phase")
        val longHistory=phase=="large"
        val down=longHistory || phase=="down"
        if(longHistory)check(ui.activity.resources.configuration.fontScale>=1.5f)
        ui.onAllNodesWithContentDescription(if(down) "Хиты 0 из 29" else "Хиты 21 из 29", substring=true, useUnmergedTree=true)
            .onFirst().assertIsEnabled().performTouchInput { click() }
        waitFor("Максимум 29")
        // A precomposed weapons page contains damage labels outside this dialog.
        val inPanel=hasAnyAncestor(isDialog())
        ui.onNode(hasText("Максимум 29") and inPanel,useUnmergedTree=true).assertIsDisplayed()
        ui.onNode(hasContentDescription("Выражение") and inPanel,useUnmergedTree=true).assertDoesNotExist()
        for (control in listOf("Настройка хитов","Урон","Лечение","Временные","Сохранить бонусы")) {
            ui.onNode(hasText(control) and inPanel,useUnmergedTree=true).assertDoesNotExist()
        }
        if(longHistory)capture("details")
        if (down) {
            for (label in listOf("Текущие хиты","0 / 29","Временные хиты","Спасброски от смерти","Успехи","1 / 3","Провалы","2 / 3"))
                ui.onNode(hasText(label) and inPanel,useUnmergedTree=true).apply {
                    if(longHistory && !isDisplayed())performScrollTo()
                    assertIsDisplayed()
                }
            if(longHistory)ui.onNodeWithText("Максимум 29",useUnmergedTree=true).apply {
                if(!isDisplayed())performScrollTo()
            }
            ui.onAllNodes(hasText("3") and inPanel and hasClickAction(),useUnmergedTree=true).assertCountEquals(0)
        }
        ui.onNodeWithText("Максимум 29",useUnmergedTree=true).performTouchInput { click() }
        waitFor("Максимум хитов")
        waitFor("Для части базы прирост по уровням не сохранён.")
        if(longHistory){
            val total=ui.onNodeWithText("Итого",useUnmergedTree=true)
            val bounds=total.assertIsDisplayed().fetchSemanticsNode().boundsInWindow
            capture("start")
            ui.onNodeWithText("Предмет",useUnmergedTree=true).performScrollTo().assertIsDisplayed()
            waitFor("Амулет неугасающего пламени последнего рассвета")
            check(total.assertIsDisplayed().fetchSemanticsNode().boundsInWindow==bounds)
            capture("end")
        } else if(down)waitFor("Предмет")
        // The popup is a separate focused window above the modal sheet.
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        ui.waitUntil(5000) { !ui.onAllNodesWithText("Максимум хитов",useUnmergedTree=true).onFirst().isDisplayed() }
        waitFor("Закрыть")
        ui.onNodeWithText("Закрыть").performClick()
        ui.waitUntil(5000) { !ui.onAllNodesWithText("Максимум 29").onFirst().isDisplayed() }
        waitFor("Режим просмотра")
    }
}
