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
class TransferRaceTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun approvalReadsTheFinalDecisionWithoutALiveUpdate() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="transfer-race")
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
        waitFor("Мел × 3")
        ui.onNodeWithText("Мел × 3").performScrollTo().performTouchInput { click() }
        waitFor("Оставляет заметную метку на камне.")
        ui.onNodeWithText("В справочник").assertIsDisplayed()
        ui.onNodeWithText("Закрыть").performClick()
        waitFor("Принять")
        ui.onNodeWithText("Принять").performScrollTo().performClick()
        waitFor("Отказали")
        ui.onNodeWithText("Отказали").assertIsDisplayed()
        text("Принять").assertCountEquals(0)
        text("Отклонить").assertCountEquals(0)
        text("Данные изменились").assertCountEquals(0)
    }
}
