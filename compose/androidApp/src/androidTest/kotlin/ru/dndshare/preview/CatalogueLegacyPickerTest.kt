package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Opens the shared spell picker on the local catalogue-reference-filters fixture. */
@RunWith(AndroidJUnit4::class)
class CatalogueLegacyPickerTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun waitFor(label:String) {
        ui.waitUntil(15000) { ui.onAllNodesWithText(label,substring=true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun previousEditionClassIsAvailableInTheSpellFilter() {
        waitFor("Аделина")
        ui.runOnUiThread {
            val current=ui.activity
            val address=Uri.parse("dndshare-preview://open/char/hero?tab=spells")
            current.startActivity(Intent(Intent.ACTION_VIEW,address,current,MainActivity::class.java))
        }
        waitFor("Найти заклинание")
        ui.onNodeWithText("Найти заклинание",substring=true).performClick()
        waitFor("Добавить заклинание")
        ui.onNodeWithContentDescription("Фильтры и книги").performClick()
        waitFor("Бард 2014")
        ui.onNodeWithText("Бард 2024").assertIsDisplayed()
        ui.onNodeWithText("Бард 2014").performClick()
        ui.onNodeWithText("Применить").performClick()
        waitFor("Классы · Бард 2014")
        ui.onNodeWithText("Классы · Бард 2014",substring=true).assertIsDisplayed()
    }
}
