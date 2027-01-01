package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Fresh wizard-profile fixture. No customer data or real creation. */
@RunWith(AndroidJUnit4::class)
class WizardProfileTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun text(label:String) = ui.onAllNodesWithText(label, useUnmergedTree=true).onFirst()
    private fun waitFor(label:String) = ui.waitUntil(20000) { text(label).isDisplayed() }

    private fun checkBackground(expected: JsonObject, saved: () -> String?) {
        waitFor("Артист")
        val key = expected.getValue("choices").jsonObject.keys.single()
        val replacement = requireNotNull(InstrumentationRegistry.getArguments().getString("replacement"))
        fun picked(field: String) = saved()?.let { Json.parseToJsonElement(it).jsonObject["choices"]
            ?.jsonObject?.get(field)?.jsonArray?.singleOrNull()?.jsonPrimitive?.content }
        fun last(label: String) = ui.onAllNodesWithText(label, useUnmergedTree = true).onLast()
        last("Владение и предмет").performScrollTo().assertIsDisplayed()
        last("Барабаны").performScrollTo().performTouchInput { click() }
        ui.waitUntil(15000) { last("Виола").isDisplayed() }
        last("Виола").performTouchInput { click() }
        ui.waitUntil(15000) { picked(key) == replacement }
        if (expected.getValue("version").jsonPrimitive.content == "2024") {
            // The tab itself has a horizontally scrollable parent. Bring the
            // entire bar into the vertical wizard viewport before tapping.
            fun tapTab(label: String) {
                val tab = text(label)
                tab.onParent().performScrollTo()
                waitFor(label)
                tab.assertIsDisplayed().performTouchInput { click() }
            }
            tapTab("50 зм")
            ui.waitUntil(15000) { picked("backgroundGold") == "yes" }
            text("50 зм").assertIsSelected()
            last("Владение").performScrollTo().assertIsDisplayed()
            assertEquals(replacement, picked(key))
            tapTab("Комплект")
            ui.waitUntil(15000) { picked("backgroundGold") == "no" }
            text("Комплект").assertIsSelected()
            last("Владение и предмет").performScrollTo().assertIsDisplayed()
        }
        assertEquals(replacement, picked(key))
    }

    @Test fun profileMatchesEdition() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="wizard-profile")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        waitFor("Аделина")
        val args = InstrumentationRegistry.getArguments()
        val key = "account:7:wizard:" + requireNotNull(args.getString("edition"))
        val seed = requireNotNull(args.getString("seed"))
        val raw = android.util.Base64.decode(seed, android.util.Base64.NO_WRAP).decodeToString()
        val expected = Json.parseToJsonElement(raw).jsonObject
        AndroidStorage(ui.activity).use { storage ->
            fun saved() = runBlocking { storage.read(key) }
            assertTrue(runBlocking { storage.replace(key,null,raw) })
            ui.runOnUiThread {
                val activity=ui.activity
                activity.startActivity(Intent(Intent.ACTION_VIEW,
                    Uri.parse("dndshare-preview://open/chars/new"),activity,MainActivity::class.java))
            }
            if (expected["step"]?.jsonPrimitive?.int == 3) {
                checkBackground(expected, ::saved)
                return@use
            }
            waitFor("Жрец")
            waitFor("Мудрость, Харизма")
            if (expected.getValue("version").jsonPrimitive.content == "2014") {
                waitFor("Подкласс")
                text("Домен Бури").performScrollTo().assertIsDisplayed()
                text("Туманное облако, Волна грома").performScrollTo().assertIsDisplayed()
            } else {
                waitFor("Архетипы · ур. 3")
                ui.onAllNodesWithText("Подкласс",useUnmergedTree=true).assertCountEquals(0)
                val details = ui.onNodeWithContentDescription("Описание · Божественный орден",useUnmergedTree=true)
                details.performScrollTo().performTouchInput { click() }
                ui.onNode(hasText("Закрыть") and hasAnyAncestor(isDialog())).performClick()
            }
            assertEquals(expected["selected"],Json.parseToJsonElement(requireNotNull(saved())).jsonObject["selected"])
        }
    }
}
