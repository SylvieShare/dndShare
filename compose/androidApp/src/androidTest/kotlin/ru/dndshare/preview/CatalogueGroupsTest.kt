package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Use --handbook-groups on the local fixture. Grouping by CR is independent of filtering. */
@RunWith(AndroidJUnit4::class)
class CatalogueGroupsTest {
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

    @Test fun groupedCollectionSurvivesRecreation() {
        waitFor("Аделина")
        open("dndshare-preview://open/handbook/objects/5?sourceVersionId=1&group=combat.cr")
        waitFor("1/8")
        ui.onNodeWithText("Сияние 3").assertDoesNotExist()
        ui.onNodeWithText("1/8").performClick()
        waitFor("Сияние 3")
        ui.onNodeWithText("1/4").performClick()
        waitFor("Сияние 4")
        waitFor("Сияние 5")
        ui.activityRule.scenario.recreate()
        waitFor("1/8")
        waitFor("Сияние 3")
        waitFor("Сияние 4")
        ui.onNodeWithText("1/8").performClick()
        ui.onNodeWithText("Сияние 3").assertDoesNotExist()
        ui.onNodeWithText("Сияние 4").assertIsDisplayed()
        ui.onNodeWithContentDescription("Фильтры и книги").performClick()
        waitFor("Группировать")
        waitFor("Опасность")
        ui.onNodeWithText("Опасность").assertIsDisplayed()
    }
}
