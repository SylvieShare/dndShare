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

    private fun values() = URL("http://127.0.0.1:18645/api/char/hero").openStream().bufferedReader().use {
        Json.parseToJsonElement(it.readText()).jsonObject.getValue("data").jsonObject.getValue("values").jsonObject
    }
    private fun visible(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        val node = ui.onAllNodes(matcher,useUnmergedTree=true).onFirst()
        ui.waitUntil(15000) { node.isDisplayed() }
        return node
    }
    private fun open(fixture:String,tab:String):JsonObject {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")==fixture)
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        visible(hasText("Аделина"))
        val before=values()
        ui.runOnUiThread {
            val uri=Uri.parse("dndshare-preview://open/char/hero?tab=$tab")
            ui.activity.startActivity(Intent(Intent.ACTION_VIEW,uri,ui.activity,MainActivity::class.java))
        }
        return before
    }

    @Test fun changingOneCirclePreservesImportedRowsAndDuplicateCircles() {
        val before=open("mixed-magic","spells")
        visible(hasContentDescription("Изменить ячейки")).performTouchInput { click() }
        visible(hasText("Нераспознанные записи",substring=true))
        visible(hasText("Недоступен"))
        visible(hasContentDescription("Круг 1 +1")).performTouchInput { click() }
        visible(hasText("Сохранить")).performTouchInput { click() }
        ui.waitUntil(15000) { values()["spells"]!=before["spells"] }
        val book=before.getValue("spells").jsonObject
        val pools=book.getValue("slot_pools").jsonObject
        val rows=pools.getValue("long_rest").jsonArray.toMutableList()
        rows[1]=JsonObject(rows[1].jsonObject+("total" to JsonPrimitive(5)))
        val expected=JsonObject(book+("slot_pools" to JsonObject(pools+("long_rest" to JsonArray(rows)))))
        assertEquals(JsonObject(before+("spells" to expected)),values())
    }

    @Test fun changingManualResourceLeavesOtherRowsInPlace() {
        val before=open("mixed-rows","abilities")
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
