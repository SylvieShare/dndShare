package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Local signed-in fixture. Logout consumes the fixture session. */
@RunWith(AndroidJUnit4::class)
class StartupTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    private fun waitFor(text:String) {
        ui.waitUntil(15000) { ui.onAllNodesWithText(text,substring=true,ignoreCase=true,useUnmergedTree=true)
            .fetchSemanticsNodes().isNotEmpty() }
    }

    private fun open(path:String) {
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(path),current,MainActivity::class.java))
        }
    }

    private fun showLogout() {
        waitFor("Аккаунт игрока")
        ui.onNodeWithContentDescription("Действия аккаунта").performClick()
        waitFor("Выйти из аккаунта")
        ui.onNodeWithText("Выйти из аккаунта").performClick()
        waitFor("Выйти из аккаунта?")
    }

    @Test fun launcherLogoutAndRestoration() {
        waitFor("Аделина")
        ui.activityRule.scenario.recreate()
        waitFor("Аделина")
        open("dndshare-preview://open/account")
        showLogout()
        ui.onNodeWithText("Отмена").performClick()
        showLogout()
        ui.waitUntil(10000) { ui.onAllNodes(hasText("Выйти") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Выйти").performClick()
        waitFor("Расы")
        ui.activityRule.scenario.recreate()
        waitFor("Расы")
        ui.onNodeWithText("Аделина", substring = true).assertDoesNotExist()
        ui.onNodeWithText("Вход в аккаунт").assertDoesNotExist()
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.waitUntil(8000) { ui.activityRule.scenario.state < androidx.lifecycle.Lifecycle.State.RESUMED }
    }
}
