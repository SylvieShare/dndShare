package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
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
class RedDamageTest {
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

    private fun values()=get("char/runner").getValue("data").jsonObject.getValue("values").jsonObject
    private fun skin()=values().getValue("cyberware").jsonObject.getValue("installations").jsonArray
        .single { it.jsonObject["uid"]==JsonPrimitive("skin") }.jsonObject
    private fun click(text:String) {
        waitFor(text)
        shown(text).performTouchInput { click() }
    }

    private fun open(tab:String) {
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/char/runner?tab=$tab"),current,MainActivity::class.java))
        }
    }

    @Test fun magazineSurvivesRecreationAndCancelledBurstDoesNotSpend() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="red-weapon")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        waitFor("Аделина")
        open("inventory")
        click("Зарядить")
        waitFor("Перезарядка")
        val ammo=ui.onNode(hasText("Винтовочный (бронебойный)") and hasAnyAncestor(isDialog()),useUnmergedTree=true)
        ammo.performTouchInput { click() }
        fun entries()=values().getValue("inventory").jsonObject.getValue("entries").jsonArray
        ui.waitUntil(12000) { entries().first().jsonObject["loaded"]==JsonPrimitive(25) }
        val loaded=entries()
        assertEquals(JsonPrimitive(10),loaded[1].jsonObject["count"])
        assertEquals(JsonPrimitive(5),loaded[2].jsonObject["count"])
        ui.activityRule.scenario.recreate()
        waitFor("Штурмовая винтовка")
        click("Атака")
        click("Обычная")
        click("Автоогонь")
        waitFor("Расход · 10 из 25 патр.")
        click("Отмена")
        waitFor("Зарядить")
        assertEquals(loaded,entries())
    }

    @Test fun therapyLimitAndImplantRemoval() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="red-implants")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        waitFor("Аделина")
        open("cyberware")
        waitFor("EMP 3")
        click("Терапия")
        val field=ui.onNode(hasSetTextAction())
        field.performTextInput("25")
        ui.onNodeWithText("Применить").assertIsNotEnabled()
        field.performTextReplacement("24")
        waitFor("До предела восстановится +17 из 24")
        click("Применить")
        waitFor("EMP 5")
        waitFor("56 / 56")
        ui.activityRule.scenario.recreate()
        waitFor("56 / 56")
        ui.onAllNodesWithText("Отключить").onFirst().performClick()
        waitFor("Включить")
        open("inventory")
        waitFor("Кибероружие или основание недоступно")
        ui.onNodeWithText("Атака").assertIsNotEnabled()
        open("cyberware")
        click("Включить")
        ui.waitUntil(12000) { ui.onAllNodesWithText("Отключить").fetchSemanticsNodes().size==2 }
        ui.onAllNodesWithText("Снять").onLast().performScrollTo().performClick()
        waitFor("Снять имплант?")
        ui.onNode(hasText("Снять") and hasAnyAncestor(isDialog())).performClick()
        waitFor("56 / 58")
        ui.waitUntil(12000) { values().getValue("inventory").jsonObject.getValue("entries").jsonArray.size==1 }
        val snapshot=values()
        val stock=snapshot.getValue("inventory").jsonObject.getValue("entries").jsonArray.single().jsonObject
        assertEquals(JsonPrimitive("pack"),stock["uid"])
        assertEquals(JsonPrimitive(10),stock["count"])
        assertEquals(JsonPrimitive(56),snapshot.getValue("humanity").jsonObject["current"])
        assertEquals(JsonPrimitive(500),snapshot.getValue("economy").jsonObject["cashEb"])
    }

    @Test fun acidReceiptShowsRemainingArmorWithoutFakeHitPointLoss() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="red-impact")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        waitFor("Аделина")
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/sessions/table?view=events"),current,MainActivity::class.java))
        }
        waitFor("Тело · 10 SP (−1)")
        shown("HP без изменений").assertIsDisplayed()
        ui.onAllNodesWithText("Урон · Кислота",useUnmergedTree=true).assertCountEquals(1)
        ui.onNodeWithText("Кислота снижает SP",substring=true).assertIsDisplayed()
        ui.onNodeWithText("Временные хиты",substring=true).assertDoesNotExist()
    }

    @Test fun armorAndImplantSurviveRecreation() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="red-damage")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        waitFor("Аделина")
        open("combat")
        click("Получить урон")
        click("Голова ×2")
        click("Половина")
        click("Критический")
        ui.onNode(hasSetTextAction()).performTextInput("12")
        waitFor("23 HP")
        assertEquals(JsonPrimitive(40),values().getValue("health").jsonObject["current"])
        click("Применить")
        ui.waitUntil(12000) { values().getValue("health").jsonObject["current"]==JsonPrimitive(23) }
        assertEquals(JsonPrimitive(1),skin().getValue("ablation").jsonObject["head"])
        ui.activityRule.scenario.recreate()
        waitFor("Получить урон")
        open("cyberware")
        waitFor("Установить имплант")
        val repair="Восстановить 1 SP · день отдыха"
        ui.waitUntil(12000) { ui.onAllNodesWithText(repair,useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty() }
        shown(repair).performScrollTo()
        click(repair)
        ui.waitUntil(12000) { skin().getValue("ablation").jsonObject["head"]==JsonPrimitive(0) }
        assertEquals(JsonPrimitive(23),values().getValue("health").jsonObject["current"])
        assertEquals(JsonPrimitive(500),values().getValue("economy").jsonObject["cashEb"])
    }
}
