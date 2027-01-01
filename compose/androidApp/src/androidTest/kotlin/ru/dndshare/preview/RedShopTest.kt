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

/** Fresh red-shop fixture. No customer data or real creation. */
@RunWith(AndroidJUnit4::class)
class RedShopTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun text(label:String) = ui.onAllNodesWithText(label, useUnmergedTree=true).onFirst()
    private fun waitFor(label:String) = ui.waitUntil(20000) { text(label).isDisplayed() }

    @Test fun removeFoundationAndRepairBasket() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("fixture") == "red-shop")
        check(ui.activity.packageName == "ru.dndshare.preview.smoke")
        waitFor("Аделина")
        val key = "account:7:red-wizard:4"
        val raw = android.util.Base64.decode(requireNotNull(args.getString("seed")), android.util.Base64.NO_WRAP).decodeToString()
        AndroidStorage(ui.activity).use { storage ->
            fun cart() = Json.parseToJsonElement(requireNotNull(runBlocking { storage.read(key) }))
                .jsonObject.getValue("cart").jsonArray.map { it.jsonObject.getValue("key").jsonPrimitive.content }
            assertTrue(runBlocking { storage.replace(key, null, raw) })
            ui.runOnUiThread {
                val activity = ui.activity
                activity.startActivity(Intent(Intent.ACTION_VIEW,
                    Uri.parse("dndshare-preview://open/chars/new"), activity, MainActivity::class.java))
            }
            waitFor("Бюджет")
            fun show(label: String) = text(label).apply {
                if (!isDisplayed()) performScrollTo()
            }.assertIsDisplayed()
            show("46 / 56")
            show("1 / 5 сл.")
            show("Изменить").performTouchInput { click() }
            val remove = "Убрать из корзины"
            waitFor(remove)
            show(remove).performTouchInput { click() }
            val clothing = "clothing-asia-pop-bottoms"
            ui.waitUntil(10000) { cart() == listOf("cyberware-interface-plugs", clothing) }
            val error = "требуется основание"
            fun insideCart(label: String) = ui.onNode(
                hasText(label, substring = true) and hasAnyAncestor(isDialog()), useUnmergedTree = true
            )
            ui.waitUntil(10000) { insideCart(error).isDisplayed() }
            show(remove).performTouchInput { click() }
            ui.waitUntil(10000) { cart() == listOf(clothing) }
            ui.waitUntil(10000) { insideCart("60 / 60").isDisplayed() }
            ui.onAllNodesWithText(error, substring = true).assertCountEquals(0)
        }
    }
}
