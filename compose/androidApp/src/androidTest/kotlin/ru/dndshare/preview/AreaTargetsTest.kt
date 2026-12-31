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
class AreaTargetsTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun outcomesStayVisibleBeforeApplyingDamage() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="area-targets")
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
        waitFor("Успех · половина урона")
        waitFor("Провал · полный урон")
        for (outcome in listOf("Успех · половина урона","Провал · полный урон")) {
            ui.onNodeWithText(outcome,useUnmergedTree=true).performScrollTo().assertIsDisplayed()
        }
        ui.onNodeWithText("Применить · 0").assertIsNotEnabled()
    }
}
