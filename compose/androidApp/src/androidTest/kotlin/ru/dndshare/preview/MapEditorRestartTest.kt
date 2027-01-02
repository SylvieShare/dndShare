package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Process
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

/** Runs with a synthetic map, a deliberately lost save response and three app processes. */
@RunWith(AndroidJUnit4::class)
class MapEditorRestartTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val mapName = "Зал после перезапуска"
    private val waiting = "Ждём подтверждения сервера. Повторим автоматически."

    private fun visible(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        val node = ui.onAllNodes(matcher).onFirst()
        ui.waitUntil(20000) { node.isDisplayed() }
        return node
    }

    private fun rename() {
        visible(hasText("Затопленный зал") and hasClickAction()).performTouchInput { click() }
        visible(hasSetTextAction()).performTextReplacement(mapName)
        visible(hasText("Готово") and hasClickAction()).performTouchInput { click() }
        visible(hasText(mapName) and hasClickAction())
    }

    private fun grid(checked: Boolean, toggle: Boolean = false) {
        visible(hasText("Настройки") and hasClickAction()).performTouchInput { click() }
        val row = visible(hasText("Показывать сетку") and hasClickAction())
        if (checked) row.assertIsOn() else row.assertIsOff()
        if (toggle) row.performTouchInput { click() }
        visible(hasText("Закрыть") and hasClickAction()).performTouchInput { click() }
    }

    private fun serverRevision(): Int {
        val request = URL("http://127.0.0.1:18645/api/maps/library").openConnection() as HttpURLConnection
        try {
            request.connectTimeout = 4000
            request.readTimeout = 4000
            val map = request.inputStream.bufferedReader().use {
                Json.parseToJsonElement(it.readText()).jsonObject
            }
            return map.getValue("revision").jsonPrimitive.int
        } finally {
            request.disconnect()
        }
    }

    @Test fun queuedMapSaveSurvivesProcessRestart() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("fixture") == "map-editor-restart")
        val phase = requireNotNull(args.getString("phase"))
        check(ui.activity.packageName == "ru.dndshare.preview.smoke")
        visible(hasText("Аделина"))
        ui.runOnUiThread {
            val activity = ui.activity
            val path = Uri.parse("dndshare-preview://open/maps/editor/library")
            activity.startActivity(Intent(Intent.ACTION_VIEW, path, activity, MainActivity::class.java))
        }
        when (phase) {
            "queue" -> {
                visible(hasText("Затопленный зал"))
                grid(checked = true, toggle = true)
                visible(hasContentDescription("Отменить")).assertIsEnabled().performTouchInput { click() }
                grid(checked = true)
                visible(hasContentDescription("Повторить")).assertIsEnabled().performTouchInput { click() }
                grid(checked = false)
                rename()
                visible(hasContentDescription("Сохранить карту") and isEnabled()).performTouchInput { click() }
                visible(hasText(waiting))
                ui.waitUntil(8000) { serverRevision() == 2 }
            }
            "offline" -> {
                visible(hasText(mapName))
                visible(hasText(waiting))
                visible(hasContentDescription("Повторить отправку")).assertIsDisplayed()
            }
            "reconnect" -> {
                visible(hasText(mapName))
                grid(checked = false)
                visible(hasText(mapName) and hasClickAction()).assertIsEnabled()
                ui.onNodeWithText(waiting).assertDoesNotExist()
                check(serverRevision() == 2) { "A replay must not create another revision" }
            }
            else -> error("Unknown map recovery phase: $phase")
        }
        InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply {
            putInt("mapEditorPid", Process.myPid())
        })
    }
}
