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
class MembershipTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun reservationMessageBelongsToTheCurrentDialog() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="membership")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        fun text(value:String) = ui.onAllNodesWithText(value,substring=true,useUnmergedTree=true)
        fun waitFor(value:String) {
            ui.waitUntil(20000) { text(value).fetchSemanticsNodes().isNotEmpty() }
        }
        waitFor("Аделина")
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/sessions/table"),current,MainActivity::class.java))
        }
        waitFor("Покинуть сессию")
        val message="Сначала завершите передачу предметов"
        repeat(2) {
            ui.onNodeWithText("Покинуть сессию").performScrollTo().performClick()
            waitFor("Выйти")
            text(message).assertCountEquals(0)
            ui.onNodeWithText("Выйти").performClick()
            waitFor(message)
            ui.onNode(hasText(message,substring=true) and hasAnyAncestor(isDialog()),useUnmergedTree=true)
                .assertIsDisplayed()
            ui.onNodeWithText("Отмена").performClick()
            ui.waitUntil(5000) { text("Выйти").fetchSemanticsNodes().isEmpty() }
            text(message).assertCountEquals(0)
        }
    }
}
