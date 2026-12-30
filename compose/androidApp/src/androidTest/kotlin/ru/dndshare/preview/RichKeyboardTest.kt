package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.WindowInsets
import android.view.inspector.WindowInspector
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextRange
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.serialization.json.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Device smoke only. The IME must be visible when the panel action is tapped. */
@RunWith(AndroidJUnit4::class)
class RichKeyboardTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    private fun visibleIme()=ui.runOnIdle {
        WindowInspector.getGlobalWindowViews().any {
            it.hasWindowFocus() && it.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true
        }
    }

    private fun shown(label:String)=ui.onAllNodesWithText(label,substring=true,useUnmergedTree=true).onFirst()
    private fun waitFor(label:String) {
        ui.waitUntil(20000) { shown(label).isDisplayed() }
    }

    private fun capture(name:String) {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val out=checkNotNull(instrumentation.targetContext.getExternalFilesDir(null))
        val image=instrumentation.uiAutomation.takeScreenshot()
        try {
            out.resolve("$name.png").outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
        } finally { image.recycle() }
    }

    private fun saved(uid:String="journal"):Pair<Int,String> {
        val connection=URL("http://127.0.0.1:18645/api/char/hero").openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout=5000
            connection.readTimeout=5000
            val hero=Json.parseToJsonElement(connection.inputStream.bufferedReader().use { it.readText() }).jsonObject
            val values=hero.getValue("data").jsonObject.getValue("values").jsonObject
            hero.getValue("version").jsonPrimitive.int to
                values.getValue("actions").jsonArray.single { it.jsonObject.getValue("uid").jsonPrimitive.content==uid }.jsonObject.getValue("description").jsonPrimitive.content
        } finally { connection.disconnect() }
    }

    private fun openActions() {
        waitFor("Аделина")
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/char/hero?tab=abilities"),current,MainActivity::class.java))
        }
    }

    @Test fun editOnlyTheSelectedReference() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="rich-insertions")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        openActions()
        val before=saved()
        waitFor("Взять Посох")
        shown("Взять Посох").performTouchInput { click(androidx.compose.ui.geometry.Offset(12f,12f)) }
        val field=ui.onNode(hasSetTextAction())
        ui.waitUntil(8000) { field.isDisplayed() }
        field.performTouchInput { click(androidx.compose.ui.geometry.Offset(width*.27f,height*.25f)) }
        try { waitFor("/handbook/item/12") } finally { capture("first-insertion") }
        ui.onAllNodesWithText("Убрать").onLast().performTouchInput { click() }
        ui.waitUntil(6000) { shown("Взять , вернуть Посох").isDisplayed() }
        ui.onNodeWithContentDescription("Отменить ввод").performTouchInput { click() }
        waitFor("1/2")
        ui.onNodeWithText("1/2").performTouchInput { click() }
        waitFor("Предмет №54")
        capture("insertion-picker")
        ui.onAllNodesWithText("Предмет №54").onLast().performTouchInput { click() }
        waitFor("2/2")
        ui.waitUntil(5000) { !visibleIme() && shown("Предмет №54").isDisplayed() }
        capture("selected-insertion")
        ui.onNodeWithContentDescription("Жирный").assertIsSelected()
        ui.onNodeWithText("Предмет №54").performTouchInput { click() }
        waitFor("/handbook/item/54")
        ui.onAllNodesWithText("Убрать").onLast().performTouchInput { click() }
        waitFor("Взять Посох, вернуть  в зал")
        assertEquals(before,saved())
        val done=ui.onNodeWithText("Готово")
        if (!done.isDisplayed()) done.performScrollTo()
        done.assertIsEnabled().performTouchInput { click() }
        val target="""<strong><a href="/handbook/item/54">Посох</a></strong>"""
        assertTrue(before.second.contains(target))
        val expected=(before.first+1) to before.second.replace(target,"")
        ui.waitUntil(10000) { saved()==expected }
        ui.activityRule.scenario.recreate()
        waitFor("Взять Посох, вернуть  в зал")
        assertEquals(expected,saved())
    }

    private fun history():JsonArray {
        val connection=URL("http://127.0.0.1:18645/api/char/hero/history").openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout=5000
            connection.readTimeout=5000
            val body=connection.inputStream.bufferedReader().use { it.readText() }
            Json.parseToJsonElement(body).jsonObject.getValue("changes").jsonArray
        } finally { connection.disconnect() }
    }

    @Test fun formattingUsesTheSelectedRangeAfterTouch() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="rich-keyboard")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        openActions()
        val before=saved()
        val baseline=history()
        val original="Отметить находку в дневнике."
        assertEquals(original,before.second)
        waitFor(original)
        shown(original).performTouchInput { click() }
        val field=ui.onNode(hasSetTextAction())
        ui.waitUntil(8000) { field.isDisplayed() }
        field.performTouchInput { click() }
        val word="находку"
        val start=original.indexOf(word)
        field.performTextInputSelection(TextRange(start,start+word.length))
        val bold=ui.onNodeWithContentDescription("Жирный")
        bold.performScrollTo().performTouchInput { click() }
        val done=ui.onNodeWithText("Готово")
        done.assertIsEnabled().performScrollTo().performTouchInput { click() }
        val expected=(before.first+1) to "<p>Отметить <strong>находку</strong> в дневнике.</p>"
        ui.waitUntil(12000) { saved()==expected }
        ui.activityRule.scenario.recreate()
        waitFor(original)
        assertEquals(expected,saved())
        val changes=history()
        assertEquals(baseline.size+1,changes.size)
        val change=changes.first().jsonObject
        assertEquals(before.first,change.getValue("fromVersion").jsonPrimitive.int)
        assertEquals(expected.first,change.getValue("version").jsonPrimitive.int)
        assertTrue(change.getValue("mutationId").jsonPrimitive.content.isNotBlank())
    }

    @Test fun editDescriptionAboveKeyboard() {
        assumeTrue(Build.VERSION.SDK_INT>=30 && InstrumentationRegistry.getArguments().getString("fixture")=="rich-keyboard")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        openActions()
        val original="Отметить находку в дневнике."
        waitFor(original)
        val before=saved()
        assertEquals(original,before.second)
        shown(original).performTouchInput { click() }
        val expand=ui.onNodeWithContentDescription("Развернуть редактор")
        ui.waitUntil(6000) { expand.isDisplayed() }
        expand.performTouchInput { click() }
        waitFor("Применить")
        val field=ui.onAllNodes(hasSetTextAction()).onLast()
        fun typeSuffix(text:String) {
            field.assertIsDisplayed().performTouchInput { click() }
            ui.waitUntil(9000) { visibleIme() }
            field.performTextInputSelection(TextRange(original.length))
            field.performTextInput(text)
            ui.waitUntil(5000) { visibleIme() && shown("Применить").isDisplayed() && ui.onAllNodes(hasText("Применить") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        }
        typeSuffix("\nСледы на тропе".repeat(24)+"\nОтменить эту часть")
        capture("long")
        ui.onAllNodesWithText("Отмена").onLast().assertIsDisplayed().performTouchInput { click() }
        waitFor("Отменить правки")
        ui.onNodeWithText("Отменить правки").performTouchInput { click() }
        ui.waitUntil(8000) { !shown("Применить").isDisplayed() && !visibleIme() }
        ui.onNode(hasSetTextAction()).assertTextContains(original)
        ui.onNodeWithText("Готово").assertIsNotEnabled()
        assertEquals(before,saved())

        expand.performTouchInput { click() }
        waitFor("Применить")
        typeSuffix(" Улика 🎲")
        capture("edited")
        ui.onNodeWithText("Применить").assertIsEnabled().performTouchInput { click() }
        ui.waitUntil(8000) { !shown("Применить").isDisplayed() }
        capture("inline")
        ui.onNode(hasSetTextAction()).assertTextContains("Улика 🎲",substring=true)
        val done=ui.onNodeWithText("Готово")
        if (!done.isDisplayed()) done.performScrollTo()
        done.assertIsDisplayed().performTouchInput { click() }
        ui.waitUntil(10000) { ui.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty() }
        waitFor(original+" Улика 🎲")
        val expected=(before.first+1) to "<p>$original Улика 🎲</p>"
        ui.waitUntil(12000) { saved()==expected }
        ui.activityRule.scenario.recreate()
        waitFor(original+" Улика 🎲")
        assertEquals(expected,saved())
        editLegacyNote(expected.first)
    }

    private fun editLegacyNote(version:Int) {
        val note="""<p dir="ltr">Старая записка · <a href="/handbook/item/54">Посох</a></p>"""
        assertEquals(version to (note+"<p>Удалить пометку</p>"),saved("legacy-text"))
        val row=shown("Удалить пометку")
        if (!row.isDisplayed()) row.performScrollTo()
        row.performTouchInput { click(topLeft+androidx.compose.ui.geometry.Offset(12f,height-9f)) }
        val expand=ui.onNodeWithContentDescription("Развернуть редактор")
        ui.waitUntil(5000) { expand.isDisplayed() }
        expand.performTouchInput { click() }
        waitFor("Применить")
        ui.waitUntil(5000) { ui.onAllNodesWithText("Только чтение").onLast().isDisplayed() }
        capture("original")
        ui.onAllNodesWithText("Убрать").onLast().performTouchInput { click() }
        waitFor("Убрать блок?")
        ui.onAllNodesWithText("Убрать").onLast().performTouchInput { click() }
        ui.waitUntil(5000) { !shown("Убрать блок?").isDisplayed() }
        ui.onNodeWithText("Применить").assertIsEnabled().performTouchInput { click() }
        ui.waitUntil(5000) { !shown("Применить").isDisplayed() }
        val done=ui.onNodeWithText("Готово")
        if (!done.isDisplayed()) done.performScrollTo()
        done.assertIsEnabled().performTouchInput { click() }
        ui.waitUntil(12000) { saved("legacy-text")==((version+1) to note) }
        ui.activityRule.scenario.recreate()
        waitFor("Старая записка")
        ui.onNodeWithText("Удалить пометку",substring=true).assertDoesNotExist()
        assertEquals((version+1) to note,saved("legacy-text"))
    }
}
