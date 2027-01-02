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
class RedSpecialAmmoTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun lastAttackRetainsItsAmmoAndManualEffectHasNoDamageAction() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture") == "red-special-ammo")
        check(ui.activity.packageName == "ru.dndshare.preview.smoke")
        fun open(route: String) {
            ui.runOnUiThread {
                val activity = ui.activity
                activity.startActivity(Intent(Intent.ACTION_VIEW,
                    Uri.parse("dndshare-preview://open/$route"),activity,MainActivity::class.java))
            }
        }
        fun shown(label: String, substring: Boolean = false): SemanticsNodeInteraction {
            val node = ui.onAllNodesWithText(label,substring=substring).onFirst()
            ui.waitUntil(20000) { node.isDisplayed() }
            return node
        }
        shown("Аделина")
        open("char/runner?tab=inventory")
        shown("Стрела (стандартная)")
        shown("Эффект").performClick()
        shown("Боеприпас").assertIsDisplayed()
        shown("Стрела (усыпляющая)")
        shown("Записать").assertIsEnabled()
        shown("Отмена").performClick()

        open("sessions/table?view=events")
        shown("Особый эффект разыгрывается отдельно.").assertIsDisplayed()
        shown("Отдельная проверка цели",substring=true)
        ui.onNodeWithText("Применить к целям").assertDoesNotExist()
        ui.onNodeWithText("Применить износ").assertDoesNotExist()
    }
}
