package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.net.URL
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RedFinishTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    private fun visible(text:String,substring:Boolean=false):SemanticsNodeInteraction {
        val rows=ui.onAllNodesWithText(text,substring=substring,ignoreCase=true,useUnmergedTree=true)
        ui.waitUntil(20000) { rows.fetchSemanticsNodes().isNotEmpty() && rows.onFirst().isDisplayed() }
        return rows.onFirst()
    }

    @Test fun restoredDraftPreviewAndSave(){
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="red-finish")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        val app=ui.activity.application as PreviewApplication
        ui.waitUntil(20000){
            val account=app.client.account.state.value
            !account.checking && account.user?.id==7L && account.edition?.sourceVersionId==4L
        }
        val raw=URL("http://127.0.0.1:18645/api/test/red-draft").openStream().bufferedReader().use { it.readText() }
        val key="account:7:red-wizard:4"
        AndroidStorage(app).use { storage ->
            fun saved()=runBlocking { storage.read(key) }
            assertTrue(runBlocking { storage.replace(key,null,raw) })
            ui.runOnUiThread {
                val activity=ui.activity
                activity.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("dndshare-preview://open/chars/new"),
                    activity,MainActivity::class.java))
            }
            val preview=visible("Предпросмотр")
            ui.waitUntil(20000) { ui.onAllNodes(hasText("Предпросмотр") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            preview.performTouchInput { click() }
            visible("К созданию")
            ui.activityRule.scenario.recreate()
            val recovered = visible("Предпросмотр")
            assertEquals(Json.parseToJsonElement(raw), Json.parseToJsonElement(requireNotNull(saved())))
            assertNull(runBlocking { storage.read(key+":creation") })
            ui.waitUntil(20000) { ui.onAllNodes(hasText("Предпросмотр") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            recovered.performTouchInput { click() }
            visible("К созданию").performTouchInput { click() }
            val create=visible("Создать")
            assertEquals(Json.parseToJsonElement(raw),Json.parseToJsonElement(requireNotNull(saved())))
            ui.waitUntil(20000) { ui.onAllNodes(hasText("Создать") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            create.performTouchInput { click() }
            visible("Инициатива",true)
            ui.waitUntil(20000) { saved()==null }
            assertNull(runBlocking { storage.read(key+":creation") })
        }
    }
}
