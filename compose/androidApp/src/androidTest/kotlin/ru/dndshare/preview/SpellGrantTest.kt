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

@RunWith(AndroidJUnit4::class)
class SpellGrantTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun chargesBelongToTheSelectedCopy() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture") == "spell-charge")
        check(ui.activity.packageName == "ru.dndshare.preview.smoke")
        fun row(value: String) = ui.onAllNodesWithText(value, substring = true, useUnmergedTree = true).onFirst()
        fun visible(value: String) {
            ui.waitUntil(20000) { row(value).isDisplayed() }
        }
        visible("Аделина")
        ui.runOnUiThread {
            val uri = Uri.parse("dndshare-preview://open/char/hero?tab=combat&session=table")
            ui.activity.startActivity(Intent(Intent.ACTION_VIEW, uri, ui.activity, MainActivity::class.java))
        }
        visible("Знак луны №1")
        visible("Знак луны №2")
        visible("2 / 4 · расход 2")
        visible("4 / 4 · расход 2")
        row("2 / 4 · расход 2").performTouchInput { click() }
        visible("Потратить 2 заряда")
        row("Потратить 2 заряда").performTouchInput { click() }
        visible("0 / 4 · расход 2")
        visible("4 / 4 · расход 2")
        row("0 / 4 · расход 2").performTouchInput { click() }
        visible("Недостаточно зарядов · нужно 2")
    }

    @Test fun inactiveItemDoesNotHideTheLearnedCopy() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture") == "grant-visibility")
        check(ui.activity.packageName == "ru.dndshare.preview.smoke")
        fun text(name:String) = ui.onAllNodesWithText(name, ignoreCase = true, useUnmergedTree = true)
        ui.waitUntil(20000) { text("Аделина").onFirst().isDisplayed() }
        for ((key,title) in listOf("spells" to "Ячейки заклинаний", "combat" to "Рукопашный удар")) {
            ui.runOnUiThread {
                val uri=Uri.parse("dndshare-preview://open/char/hero?tab=$key")
                ui.activity.startActivity(Intent(Intent.ACTION_VIEW,uri,ui.activity,MainActivity::class.java))
            }
            try {
                ui.waitUntil(15000) { text(title).onFirst().isDisplayed() }
            } catch (failure: AssertionError) {
                throw AssertionError("$key: " + ui.onRoot(useUnmergedTree=true).printToString(20),failure)
            }
            ui.waitUntil(15000) { text("Волшебная рука").onFirst().isDisplayed() }
            ui.waitForIdle()
            text("Волшебная рука").assertCountEquals(1)
            text("Путеводный огонь").assertCountEquals(0)
        }
    }
}
