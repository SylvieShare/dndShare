package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.serialization.json.*
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.net.URL

@RunWith(AndroidJUnit4::class)
class MixedRowsTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun changingManualResourceLeavesOtherRowsInPlace() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture") == "mixed-rows")
        check(ui.activity.packageName == "ru.dndshare.preview.smoke")
        fun values() = URL("http://127.0.0.1:18645/api/char/hero").openStream().bufferedReader().use {
            Json.parseToJsonElement(it.readText()).jsonObject.getValue("data").jsonObject.getValue("values").jsonObject
        }
        fun visible(matcher: SemanticsMatcher): SemanticsNodeInteraction {
            val node = ui.onAllNodes(matcher,useUnmergedTree=true).onFirst()
            ui.waitUntil(15000) { node.isDisplayed() }
            return node
        }
        visible(hasText("Аделина"))
        val before=values()
        ui.runOnUiThread {
            val uri=Uri.parse("dndshare-preview://open/char/hero?tab=abilities")
            ui.activity.startActivity(Intent(Intent.ACTION_VIEW,uri,ui.activity,MainActivity::class.java))
        }
        visible(hasContentDescription("Изменить ресурсы")).performTouchInput { click() }
        visible(hasText("Строки в другом формате",substring=true))
        visible(hasContentDescription("Изменить · Руны")).performTouchInput { click() }
        val field=visible(hasSetTextAction() and hasText("Руны"))
        field.performTextReplacement("Метки")
        visible(hasText("Сохранить")).performTouchInput { click() }
        ui.waitUntil(15000) { values()["resources"] != before["resources"] }
        val expected=before.getValue("resources").jsonArray.toMutableList()
        expected[4]=JsonObject(expected[4].jsonObject+("title" to JsonPrimitive("Метки")))
        assertEquals(JsonObject(before+("resources" to JsonArray(expected))),values())
    }
}
