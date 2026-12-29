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
