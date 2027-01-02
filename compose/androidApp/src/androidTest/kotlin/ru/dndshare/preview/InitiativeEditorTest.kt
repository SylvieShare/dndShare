package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.serialization.json.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InitiativeEditorTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun visible(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        val node = ui.onAllNodes(matcher).onFirst()
        ui.waitUntil(15000) { node.isDisplayed() }
        return node
    }

    private fun openEditor(name: String): SemanticsNodeInteraction {
        visible(hasContentDescription("Инициатива · $name ·", substring = true) and hasClickAction()).performClick()
        visible(hasText("Сохранить") and hasClickAction()).assertIsNotEnabled()
        return visible(hasContentDescription("Значение инициативы") and hasSetTextAction()).also {
            it.performTouchInput { click() }
        }
    }

    private fun read(): JsonObject {
        val request = URL("http://127.0.0.1:18645/api/sessions/table/encounter").openConnection() as HttpURLConnection
        try {
            request.connectTimeout = 4000
            request.readTimeout = 4000
            return request.inputStream.bufferedReader().use {
                Json.parseToJsonElement(it.readText()).jsonObject
            }
        } finally {
            request.disconnect()
        }
    }

    private fun initiative(uid: String): JsonElement? = read().getValue("data").jsonObject
        .getValue("combatants").jsonArray.map { it.jsonObject }
        .single { it.getValue("uid").jsonPrimitive.content == uid }["initiative"]

    @Test fun editNegativeZeroAndEmptyWithoutMovingTheTurn() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture") == "initiative-editor")
        check(ui.activity.packageName == "ru.dndshare.preview.smoke")
        visible(hasText("Аделина"))
        ui.runOnUiThread {
            val activity = ui.activity
            val route = Uri.parse("dndshare-preview://open/sessions/table?view=combat")
            activity.startActivity(Intent(Intent.ACTION_VIEW, route, activity, MainActivity::class.java))
        }

        val initialVersion = read().getValue("version").jsonPrimitive.int
        openEditor("Лиса").performTextReplacement("4")
        visible(hasContentDescription("Сменить знак инициативы")).performTouchInput { click() }
        visible(hasText("Сохранить") and isEnabled()).performTouchInput { click() }
        ui.waitUntil(8000) { initiative("actor-2") == JsonPrimitive(-4) }

        openEditor("Грифон").performTextReplacement("5")
        visible(hasText("Отмена") and hasClickAction()).performTouchInput { click() }
        ui.waitUntil(8000) {
            ui.onAllNodesWithContentDescription("Значение инициативы").fetchSemanticsNodes().isEmpty()
        }
        check(read().getValue("version").jsonPrimitive.int == initialVersion + 1)

        val zero = openEditor("Грифон")
        zero.assertIsFocused().performTextReplacement("0")
        ui.waitUntil(5000) { zero.fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text == "0" }
        visible(hasText("Сохранить") and isEnabled()).performTouchInput { click() }
        ui.waitUntil(8000) { initiative("actor-0") == JsonPrimitive(0) }
        val board = read().getValue("data").jsonObject
        check(board.getValue("turnIndex").jsonPrimitive.int == 0)
        check(board.getValue("round").jsonPrimitive.int == 3)

        openEditor("Лиса")
        visible(hasText("Очистить") and hasClickAction()).performTouchInput { click() }
        visible(hasText("Сохранить") and isEnabled()).performTouchInput { click() }
        ui.waitUntil(8000) { initiative("actor-2") == JsonNull }
        check(read().getValue("version").jsonPrimitive.int == initialVersion + 3)
    }
}
