package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DescriptionRollTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    private fun shown(text:String)=ui.onAllNodesWithText(text,useUnmergedTree=true).onFirst()
    private fun waitFor(text:String)=ui.waitUntil(15000) { shown(text).isDisplayed() }

    private fun get(path:String):JsonObject {
        val connection=URL("http://127.0.0.1:18645/api/"+path).openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout=5000
            connection.readTimeout=5000
            Json.parseToJsonElement(connection.inputStream.bufferedReader().use { it.readText() }).jsonObject
        } finally { connection.disconnect() }
    }

    private fun events()=get("sessions/table/events").getValue("events").jsonArray

    @Test fun personalFormulaSharesOnlyAfterConsent() {
        val fixture=InstrumentationRegistry.getArguments().getString("fixture")
        assumeTrue(fixture=="note-red" || fixture=="note-v20")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        val red=fixture=="note-red"
        waitFor(if(red) "Астра" else "Агата")
        val original=get("char/hero")
        val tab=if(red) "personality" else "journal"
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/char/hero?tab=$tab&session=table"),current,MainActivity::class.java))
        }
        val formula=SemanticsMatcher("Inline roll") {
            it.config.getOrNull(SemanticsActions.OnClick)?.label=="Бросить 2к6 + 1d4 − 2"
        }
        val nodes=ui.onAllNodes(formula,useUnmergedTree=true)
        ui.waitUntil(20000) { nodes.fetchSemanticsNodes().isNotEmpty() }
        nodes.onFirst().performScrollTo().performTouchInput { click() }
        waitFor("Добыча")
        shown("Добыча").performTouchInput { click() }
        waitFor("Отправить в хронику")
        assertTrue(events().isEmpty())
        shown("Отправить в хронику").performTouchInput { click() }
        ui.waitUntil(10000) { events().size==1 }
        val event=events().single().jsonObject
        assertEquals("hero",event.getValue("actorCharUuid").jsonPrimitive.content)
        assertEquals("Добыча",event.getValue("action").jsonPrimitive.content)
        val result=event.getValue("data").jsonObject.getValue("result").jsonObject
        val total=result.getValue("parts").jsonArray.take(2).sumOf { part ->
            part.jsonObject.getValue("rolls").jsonArray.sumOf { it.jsonPrimitive.int }
        }-2
        assertEquals(total,result.getValue("total").jsonPrimitive.int)
        shown(total.toString()).assertIsDisplayed()
        assertEquals(original,get("char/hero"))
    }

    private fun openCast(session:String) {
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/char/hero?tab=spells&session=$session"),current,MainActivity::class.java))
        }
        val spell=shown("Путеводный огонь")
        ui.waitUntil(15000) { ui.onAllNodesWithText("Путеводный огонь",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty() }
        spell.performScrollTo().performClick()
        waitFor("Использовать на…")
        shown("Использовать на…").performClick()
    }

    @Test fun groupCastRequiresConsentAndSpendsOneSlotForThreeTargets() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="group-cast")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        waitFor("Аделина")
        val version=get("char/hero").getValue("version").jsonPrimitive.int
        openCast("table")
        waitFor("Мирра")
        for (name in listOf("На себя","Мирра","Астра")) shown(name).assertIsDisplayed().performClick()
        ui.onNodeWithText("Применить · 3").assertIsNotEnabled()
        assertEquals(version,get("char/hero").getValue("version").jsonPrimitive.int)
        ui.onAllNodes(isToggleable() and hasAnySibling(hasText("Условия выполнены")),useUnmergedTree=true).onLast()
            .assertIsDisplayed().performClick()
        ui.onNodeWithText("Применить · 3").assertIsEnabled().performClick()
        fun offers()=get("char/hero/item-transfers").getValue("transfers").jsonArray
        ui.waitUntil(10000) { offers().size==2 }
        assertEquals(setOf("peer-0","peer-1"),offers().map { it.jsonObject.getValue("recipientCharUuid").jsonPrimitive.content }.toSet())
        val after=get("char/hero")
        assertEquals(version+1,after.getValue("version").jsonPrimitive.int)
        val pools=after.getValue("data").jsonObject.getValue("values").jsonObject.getValue("spells").jsonObject.getValue("slot_pools").jsonObject
        assertEquals(2,pools.getValue("long_rest").jsonArray.first().jsonObject.getValue("used").jsonPrimitive.int)
        waitFor("КОНЦЕНТРАЦИЯ")
    }

    @Test fun expiredCampaignRequiresSelectionBeforeCasting() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="spells")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        waitFor("Аделина")
        val original=get("char/hero")
        openCast("expired")
        waitFor("Предыдущая сессия недоступна.")
        ui.onNodeWithText("Применить").assertIsNotEnabled()
        assertEquals(original,get("char/hero"))
        shown("Выбрать").performClick()
        waitFor("Маяк на скалах")
        shown("Маяк на скалах").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("Предыдущая сессия недоступна.").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithText("Применить").assertIsEnabled().performClick()
        fun used()=get("char/hero").getValue("data").jsonObject.getValue("values").jsonObject
            .getValue("spells").jsonObject.getValue("slot_pools").jsonObject.getValue("long_rest").jsonArray
            .first().jsonObject.getValue("used").jsonPrimitive.int
        ui.waitUntil(10000) { used()==2 }
        assertEquals(original.getValue("version").jsonPrimitive.int+1,get("char/hero").getValue("version").jsonPrimitive.int)
    }

    @Test fun shareOneResultWithoutRerolling() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="rich-roll")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        waitFor("Аделина")
        val original=get("char/veiled")
        assertTrue(events().isEmpty())
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/char/veiled?tab=abilities"),current,MainActivity::class.java))
        }
        val shortcut=ui.onNodeWithContentDescription("Броски · Тайник")
        ui.waitUntil(20000) { shortcut.isDisplayed() }
        shortcut.performTouchInput { click() }
        waitFor("Добыча")
        ui.onAllNodesWithText("Добыча",useUnmergedTree=true).assertCountEquals(1)
        shown("Добыча").performTouchInput { click() }
        waitFor("Тайник · Добыча")
        shown("Тайник · Добыча").performTouchInput { click() }
        waitFor("Отправить в хронику")
        assertTrue(events().isEmpty())
        shown("Отправить в хронику").performTouchInput { click() }
        ui.waitUntil(10000) { events().size==1 }
        val event=events().single().jsonObject
        assertEquals("veiled",event.getValue("actorCharUuid").jsonPrimitive.content)
        assertEquals("Тайник · Добыча",event.getValue("action").jsonPrimitive.content)
        val result=event.getValue("data").jsonObject.getValue("result").jsonObject
        assertEquals("2к6 + 1d4 − 2",result.getValue("expression").jsonPrimitive.content)
        val parts=result.getValue("parts").jsonArray
        val total=parts.take(2).sumOf { part -> part.jsonObject.getValue("rolls").jsonArray.sumOf { it.jsonPrimitive.int } }-2
        assertEquals(total,result.getValue("total").jsonPrimitive.int)
        shown(total.toString()).assertIsDisplayed()
        assertEquals(original,get("char/veiled"))
    }
}
