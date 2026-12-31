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
class ManualOutcomeTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun rollAndAppliedDecisionAreDistinct() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="manual-outcome")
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
        waitFor("Страж · Успех по броску")
        waitFor("Решение мастера · Провал")
        ui.onNodeWithText("Решение мастера · Провал").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Временные хиты поглотили 3").performScrollTo().assertIsDisplayed()
        text("Применить провал").assertCountEquals(0)
        text("Применить успех").assertCountEquals(0)
    }
}
