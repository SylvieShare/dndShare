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
class TimerCreationTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun visibilityIsOneShot() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="timer-creation")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        ui.waitUntil(20000) { ui.onAllNodesWithText("Аделина").fetchSemanticsNodes().isNotEmpty() }
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/sessions/table?view=events"),current,MainActivity::class.java))
        }
        val timer=ui.onNodeWithContentDescription("Таймеры")
        ui.waitUntil(20000) { timer.isDisplayed() }
        timer.performTouchInput { click() }
        val fields=ui.onAllNodes(hasSetTextAction())
        ui.waitUntil(8000) { fields.fetchSemanticsNodes().size==3 }
        val visibility=ui.onNode(isToggleable())
        val submit=ui.onNodeWithText("Запустить таймер")
        fun start(name:String) {
            fields[0].performTextReplacement(name)
            submit.assertIsEnabled().performScrollTo().performTouchInput { click() }
            ui.waitUntil(10000) { ui.onAllNodes(hasText("Все таймеры · "+if(name=="Signal")"1" else "2")).fetchSemanticsNodes().isNotEmpty() }
            visibility.assertIsOff()
        }
        visibility.assertIsOff()
        ui.onNodeWithText("1 мин").performTouchInput { click() }
        fields[2].performTextReplacement("02")
        visibility.performScrollTo().performTouchInput { click() }
        visibility.assertIsOn()
        start("Signal")
        ui.onNodeWithText("10 мин").performScrollTo().performTouchInput { click() }
        start("Hidden")
    }
}
