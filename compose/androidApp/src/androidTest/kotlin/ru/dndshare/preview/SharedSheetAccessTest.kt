package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SharedSheetAccessTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    private fun waitFor(label:String)=ui.waitUntil(20000) {
        ui.onAllNodesWithText(label,useUnmergedTree=true).onFirst().isDisplayed()
    }

    private fun noLocalCopy() {
        AndroidStorage(ui.activity).use { db ->
            for (key in listOf("sheet:hero","sheet-library:hero")) {
                assertNull(runBlocking { db.read("account:7:$key") })
            }
        }
        assertEquals(7L,(ui.activity.application as PreviewApplication).client.account.state.value.user?.id)
    }

    @Test fun rapidResumeClosesRevokedSheetAndItsDialog() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="revoke-viewer")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/char/hero"),current,MainActivity::class.java))
        }
        waitFor("Режим просмотра")
        noLocalCopy()
        ui.onAllNodesWithContentDescription("Хиты 21 из 29",substring=true,useUnmergedTree=true)
            .onFirst().performTouchInput { click() }
        waitFor("Максимум 29")
        ui.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        ui.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        waitFor("Доступ к листу закрыт")
        ui.onNodeWithText("Аделина",useUnmergedTree=true).assertDoesNotExist()
        ui.onNodeWithText("Максимум 29",useUnmergedTree=true).assertDoesNotExist()
        ui.onNodeWithText("К персонажам").performClick()
        waitFor("Агата")
        noLocalCopy()
    }
}
