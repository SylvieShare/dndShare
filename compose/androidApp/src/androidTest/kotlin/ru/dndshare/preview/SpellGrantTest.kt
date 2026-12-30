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
