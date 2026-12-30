package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import java.net.URL
import kotlinx.serialization.json.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VampireRanksTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    private fun waitFor(label:String) = ui.waitUntil(20000) {
        ui.onAllNodesWithText(label,ignoreCase=true,useUnmergedTree=true).onFirst().isDisplayed()
    }

    @Test fun importedRowsRemainInTheirOriginalPositions() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="vampire-mixed")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        fun values()=URL("http://127.0.0.1:18645/api/char/night").openStream().bufferedReader().use {
            Json.parseToJsonElement(it.readText()).jsonObject.getValue("data").jsonObject.getValue("values").jsonObject
        }
        waitFor("Аделина")
        val before=values()
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/char/night?tab=advantages"),current,MainActivity::class.java))
        }
        waitFor("Тень")
        ui.onNodeWithContentDescription("Дисциплина 1 · 1 из 5").assertDoesNotExist()
        ui.onNodeWithContentDescription("Дисциплина 3 · 1 из 5").assertIsNotSelected()
        ui.onNodeWithContentDescription("Тень · 4 из 5").performClick()
        ui.waitUntil(15000) { values()["disciplines"]!=before["disciplines"] }
        val rows=before.getValue("disciplines").jsonArray.toMutableList()
        rows[1]=JsonObject(rows[1].jsonObject+("value" to JsonPrimitive(4)))
        assertEquals(JsonObject(before+("disciplines" to JsonArray(rows))),values())
        ui.activityRule.scenario.recreate()
        waitFor("Тень")
        ui.onNodeWithContentDescription("Тень · 4 из 5").assertIsSelected()
    }

    @Test fun renameAfterRecreationAndCancelNewName() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="vampire")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        waitFor("Аделина")
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/char/night?tab=advantages"),current,MainActivity::class.java))
        }
        waitFor("Присутствие")
        ui.onNodeWithText("Присутствие").performClick()
        waitFor("Дисциплина · 1")
        ui.onNodeWithText("Сохранить").assertIsNotEnabled()
        ui.onNode(hasSetTextAction()).performTextReplacement("Величие")
        ui.activityRule.scenario.recreate()
        waitFor("Дисциплина · 1")
        ui.onNode(hasSetTextAction() and hasText("Величие")).assertIsDisplayed()
        ui.onNodeWithText("Сохранить").assertIsEnabled().performClick()
        ui.waitUntil(15000) { ui.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty() }
        waitFor("Величие")
        ui.onNodeWithContentDescription("Величие · 3 из 5").assertIsSelected()
        ui.onNodeWithContentDescription("Величие · 4 из 5").assertIsNotSelected()
        ui.onAllNodesWithText("Добавить").onFirst().performClick()
        waitFor("Дисциплина · 2")
        ui.onNode(hasSetTextAction()).performTextReplacement("Отмена проверки")
        ui.onNodeWithText("Отмена").performClick()
        ui.waitUntil(8000) { ui.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithText("Отмена проверки").assertDoesNotExist()
        ui.onAllNodesWithText("Добавить").assertCountEquals(2)
        // A rank can be assigned before its title. The new free slot follows it.
        ui.onNodeWithContentDescription("Дисциплина 2 · 2 из 5").performClick()
        waitFor("Без названия")
        ui.onNodeWithContentDescription("Дисциплина 2 · 2 из 5").assertIsSelected()
        ui.onNodeWithContentDescription("Дисциплина 3 · 1 из 5").assertIsNotSelected()
        ui.onNodeWithText("Без названия").performClick()
        waitFor("Дисциплина · 2")
        ui.onNode(hasSetTextAction()).performTextReplacement("Стремительность")
        ui.onNodeWithText("Сохранить").performClick()
        ui.waitUntil(8000) { ui.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithContentDescription("Стремительность · 2 из 5").assertIsSelected()
        ui.activityRule.scenario.recreate()
        waitFor("Величие")
        waitFor("Стремительность")
        ui.onNodeWithContentDescription("Стремительность · 2 из 5").assertIsSelected()
        ui.onNodeWithText("Отмена проверки").assertDoesNotExist()
    }
}
