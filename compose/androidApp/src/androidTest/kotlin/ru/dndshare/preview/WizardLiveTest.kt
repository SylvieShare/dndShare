package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WizardLiveTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun waitFor(label:String) = ui.waitUntil(20000) {
        ui.onAllNodesWithText(label, useUnmergedTree=true).onFirst().isDisplayed()
    }

    @Test fun syncWhileEditingPersonalChoice() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="wizard-live")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        waitFor("Аделина")
        AndroidStorage(ui.activity).use { storage ->
            val key="account:7:wizard:1"
            val library="account:7:library:1"
            fun read(k:String)=runBlocking { storage.read(k) }
            fun choices()=Json.parseToJsonElement(requireNotNull(read(key))).jsonObject.getValue("choices").jsonObject
            ui.waitUntil(15000) { read(library)!=null }
            val seed="""{"editionId":1,"version":"2014","step":1,"name":"Мира",
                "selected":{"race":50,"charClass":51},"contentSources":{"mode":"selected","ids":[1],"allowLegacy":false},
                "choices":{"cantrips":["53"],"spells1":["1054"],"feats":["55"],"55|ability":["1"],"55|companion":["1201"]}}"""
            assertTrue(runBlocking { storage.replace(key,null,seed) })
            ui.runOnUiThread {
                val activity=ui.activity
                activity.startActivity(Intent(Intent.ACTION_VIEW,
                    Uri.parse("dndshare-preview://open/chars/new"),activity,MainActivity::class.java))
            }
            waitFor("Сила, Ворон")
            val old=requireNotNull(read(library))
            val stale=JsonObject(Json.parseToJsonElement(old).jsonObject+("checkedAt" to JsonPrimitive(0)))
            assertTrue(runBlocking { storage.replace(library,old,stale.toString()) })
            ui.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            ui.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            ui.waitUntil(15000) { read("$library:progress")!=null }
            ui.onNodeWithContentDescription("Настроить черту").performClick()
            waitFor("Ворон")
            ui.onNodeWithText("Ловкость").performClick()
            assertEquals(Json.parseToJsonElement("""["1054"]"""),choices()["spells1"])
            val connection=URL("http://127.0.0.1:18645/api/test/wizard-release").openConnection() as HttpURLConnection
            try {
                connection.requestMethod="POST"
                connection.readTimeout=5000
                connection.connectTimeout=5000
                val result=connection.inputStream.bufferedReader().use { it.readText() }
                assertEquals(JsonPrimitive(true),Json.parseToJsonElement(result).jsonObject["pending"])
            } finally { connection.disconnect() }
            waitFor("Лис")
            for (name in listOf("Ворон","Скрытый","Из дополнения")) ui.onNodeWithText(name).assertDoesNotExist()
            ui.onNodeWithText("Применить").assertIsNotEnabled()
            ui.waitUntil(8000) { choices()["spells1"]?.jsonArray.isNullOrEmpty() }
            assertEquals(Json.parseToJsonElement("""["1"]"""),choices()["55|ability"])
            ui.onNodeWithText("Лис").performClick()
            ui.onNodeWithText("Применить").assertIsEnabled().performClick()
            ui.waitUntil(8000) { choices()["55|companion"]==Json.parseToJsonElement("""["1202"]""") }
            val saved=choices()
            assertEquals(Json.parseToJsonElement("""["2"]"""),saved["55|ability"])
            assertEquals(Json.parseToJsonElement("""["53"]"""),saved["cantrips"])
            assertTrue(saved["spells1"]?.jsonArray.isNullOrEmpty())
            ui.activityRule.scenario.recreate()
            waitFor("Ловкость, Лис")
            assertEquals(saved,choices())
        }
    }
}
