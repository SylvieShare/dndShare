package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Uses the isolated --spell-components fixture. */
@RunWith(AndroidJUnit4::class)
class SpellComponentsTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun materialPriceUsesOneMenuInCatalogueAndOnSheet() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture") == "spell-components")
        check(ui.activity.packageName == "ru.dndshare.preview.smoke")
        val trigger = hasContentDescription("Компоненты заклинания: В · С · М") and hasClickAction()
        val price = hasText("300 зм")
        for (route in listOf("handbook/objects/5?sourceVersionId=1&item=151", "char/hero?tab=spells")) {
            ui.runOnUiThread {
                val activity = ui.activity
                val address = Uri.parse("dndshare-preview://open/$route")
                activity.startActivity(Intent(Intent.ACTION_VIEW, address, activity, MainActivity::class.java))
            }
            ui.waitUntil(15000) { ui.onAllNodes(trigger).fetchSemanticsNodes().isNotEmpty() }
            ui.onNode(price, useUnmergedTree = true).assertDoesNotExist()
            ui.onNode(trigger).performTouchInput { click() }
            ui.waitUntil(8000) { ui.onAllNodes(price, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            ui.onNode(price, useUnmergedTree = true).assertIsDisplayed()
            ui.onNodeWithText("бриллианты, расходуемые заклинанием", substring = true, useUnmergedTree = true)
                .assertIsDisplayed()
            pressBack()
            ui.waitUntil(5000) { ui.onAllNodes(price, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
            ui.onNode(trigger).assertIsDisplayed()
        }
    }
}
