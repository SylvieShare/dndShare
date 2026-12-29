package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ResourceReviewTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    private fun shown(text:String)=ui.onAllNodesWithText(text,useUnmergedTree=true).onFirst()
    private fun click(text:String) {
        ui.waitUntil(15000) { shown(text).isDisplayed() }
        shown(text).performTouchInput { click() }
    }

    private fun sheet(body:JsonObject?=null):JsonObject {
        val path="http://127.0.0.1:18645/api/char/hero"+if(body==null) "" else "/data"
        val connection=URL(path).openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout=5000
            connection.readTimeout=5000
            if (body!=null) {
                connection.requestMethod="PATCH"
                connection.doOutput=true
                connection.setRequestProperty("Content-Type","application/json")
                connection.outputStream.use { it.write(body.toString().encodeToByteArray()) }
            }
            assertEquals(200,connection.responseCode)
            Json.parseToJsonElement(connection.inputStream.bufferedReader().use { it.readText() }).jsonObject
        } finally { connection.disconnect() }
    }

    @Test fun staleReviewRefreshesWithoutAnotherWrite() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="resource-revoked")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        ui.waitUntil(20000) { shown("Аделина").isDisplayed() || shown("Вега").isDisplayed() }
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/char/hero?tab=abilities&session=table"),current,MainActivity::class.java))
        }
        val orb=ui.onNodeWithContentDescription("Печати · оставить 3 из 4")
        ui.waitUntil(20000) { orb.isDisplayed() }
        orb.performTouchInput { click() }
        click("Сравнить правки")
        click("Сохранить без хроники")
        val initial=sheet()
        val resources=initial.getValue("data").jsonObject.getValue("values").jsonObject.getValue("resources").jsonArray
        val changed=JsonObject(resources.single().jsonObject+("value" to JsonPrimitive(2)))
        sheet(buildJsonObject {
            put("baseVersion",initial.getValue("version"))
            put("mutationId",UUID.randomUUID().toString())
            putJsonArray("patches") { addJsonObject {
                put("op","set")
                putJsonArray("path") { add("values"); add("resources") }
                put("value",JsonArray(listOf(changed)))
            } }
        })
        val winner=sheet()
        click("Применить")
        ui.waitUntil(15000) { shown("Лист изменился. Сравнение обновлено, предыдущий выбор сброшен.").isDisplayed() }
        ui.onNodeWithText("Сохранить без хроники").assertDoesNotExist()
        shown("2").assertIsDisplayed()
        shown("3").assertIsDisplayed()
        click("Пропустить правку")
        click("Применить")
        ui.waitUntil(15000) { shown("2 / 4").isDisplayed() }
        assertEquals(winner, sheet())
    }
}
