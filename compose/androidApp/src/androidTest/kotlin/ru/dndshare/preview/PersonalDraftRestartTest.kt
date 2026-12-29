package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextRange
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Same fixture server for both phases, new app process for resume. */
@RunWith(AndroidJUnit4::class)
class PersonalDraftRestartTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    private fun waitFor(label:String)=ui.waitUntil(20000) {
        ui.onAllNodesWithText(label,substring=true,useUnmergedTree=true).onFirst().isDisplayed()
    }

    @Test fun resumeUnconfirmedNotes() {
        val args=InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("fixture")=="personal-notes")
        val phase=args.getString("phase")
        require(phase=="hold" || phase=="resume")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        val panel=args.getString("editor")=="panel"
        val upgrade=args.getString("fromPrevious")=="true"
        val original="Проверить карту библиотеки"
        val suffix=" · северная дверь"
        waitFor("Аделина")
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/char/hero?tab=journal"),current,MainActivity::class.java))
        }
        waitFor(original)
        AndroidStorage(ui.activity).use { db->
            fun read(key:String)=runBlocking { db.read("account:7:"+key) }
            fun fields()=read("form:item:personal:hero:notes")?.let {
                Json.parseToJsonElement(it).jsonObject.getValue("fields").jsonObject
            }
            fun text()=fields()?.get(if (panel) "panel" else "content")?.jsonPrimitive?.content
            val previousKey="form:personal:hero:notes"
            val previous=if (upgrade) requireNotNull(read(previousKey)) else null
            if (phase=="resume") {
                waitFor("Черновик")
                if (upgrade) {
                    assertNull(fields())
                    assertEquals(previous,read(previousKey))
                } else assertEquals("<p>"+original+suffix+"</p>",text())
            } else assertNull(text())
            assertNull(read("pending"))
            ui.onNodeWithText(original,substring=true,useUnmergedTree=true).performTouchInput { click() }
            if (panel) {
                if (phase=="hold") {
                    val expand=ui.onNodeWithContentDescription("Развернуть редактор")
                    ui.waitUntil(8000) { expand.isDisplayed() }
                    expand.performTouchInput { click() }
                }
                waitFor("Применить")
            }
            val field=ui.onAllNodes(hasSetTextAction()).onLast()
            ui.waitUntil(8000) { field.isDisplayed() }
            if (phase=="hold") {
                field.performTextInputSelection(TextRange(original.length))
                field.performTextInput(suffix)
                ui.waitUntil(10000) { text()=="<p>"+original+suffix+"</p>" }
                if (panel) assertEquals(JsonPrimitive(original),fields()?.get("content"))
                assertNull(read("pending"))
            } else {
                if (upgrade) {
                    assertNull(read(previousKey))
                    assertEquals(previous,read("form:item:personal:hero:notes"))
                }
                field.assertTextContains(original+suffix)
                if (panel) {
                    ui.onNodeWithText("Применить").assertIsEnabled().performTouchInput { click() }
                    ui.waitUntil(8000) {
                        val saved=fields()
                        saved?.get("content")==JsonPrimitive("<p>"+original+suffix+"</p>") && "panel" !in saved.orEmpty()
                    }
                    assertNull(read("pending"))
                }
                ui.onNodeWithText("Готово").assertIsEnabled().performTouchInput { click() }
                ui.waitUntil(10000) { fields()==null && ui.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty() }
                waitFor(original+suffix)
                ui.waitUntil(10000) { read("pending")==null }
            }
        }
    }
}
