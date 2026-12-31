package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InventoryGridTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun transferThenReopen() {
        val args=InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("fixture")=="inventory-grid")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        ui.waitUntil(20000) { ui.onAllNodesWithText("Аделина").onFirst().isDisplayed() }
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/char/hero?tab=inventory"),current,MainActivity::class.java))
        }
        fun cell(name:String)=ui.onAllNodesWithContentDescription(name,useUnmergedTree=true).onFirst()
        val chalk=cell("Мел")
        val rope=cell("Верёвка")
        ui.waitUntil(18000) { chalk.isDisplayed() && rope.isDisplayed() }
        val empty=ui.onAllNodesWithContentDescription("Добавить предмет",useUnmergedTree=true)
        fun center(node:SemanticsNodeInteraction)=node.fetchSemanticsNode().boundsInWindow.center
        if(args.getString("phase")=="move"){
            val destination=empty.onLast().assertIsDisplayed()
            val delta=center(destination)-center(chalk)
            check(delta.x>0 && delta.y>0)
            chalk.performTouchInput { down(center) }
            SystemClock.sleep(500)
            chalk.performTouchInput {
                advanceEventTime(500)
                moveBy(delta*.5f,delayMillis=50)
                moveBy(delta*.5f,delayMillis=70)
                up()
            }
        }
        ui.waitUntil(10000) { center(chalk).y>center(rope).y && center(chalk).x>center(rope).x }
        chalk.assertIsDisplayed()
        rope.assertIsDisplayed()
    }
}
