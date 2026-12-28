package ru.dndshare.preview

import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.dndshare.client.character.SheetEngine as Calculator

/** Inject the fault at the engine boundary, then calculate the same sheet through JNI. */
@RunWith(AndroidJUnit4::class)
class SheetCalculationTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    private fun waitFor(label:String) {
        ui.waitUntil(15000) {
            ui.onAllNodesWithText(label,substring=true,ignoreCase=true,useUnmergedTree=true)
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun retryAndExitWithoutChangingTheSelectedSheet() {
        val broken=AtomicBoolean(true)
        val ready=AtomicBoolean(false)
        val engine=Calculator {
            if (broken.get()) """{"error":"unavailable"}"""
            else SheetEngine.calculate(it).also { result -> ready.set(result.contains("\"metrics\"")) }
        }
        val nav=Navigation("/char/hero?tab=weapons")
        ui.runOnUiThread {
            val app=ui.activity.application as PreviewApplication
            val picker=ui.activity.photos
            ui.activity.setContent { DndApp(app.client,app.platform,nav,engine=engine,photos=picker) }
        }
        waitFor("Модуль расчётов недоступен")
        ui.onNodeWithText("К персонажам").assertIsDisplayed()
        broken.set(false)
        ui.onNodeWithText("Повторить расчёт").performClick()
        ui.waitUntil(15000) { ready.get() }
        waitFor("Аделина")
        ui.onNodeWithText("Повторить расчёт").assertDoesNotExist()
        ui.runOnIdle { assertEquals("/char/hero?tab=weapons",nav.current) }
        broken.set(true)
        ui.runOnUiThread { nav.go("/char/night") }
        waitFor("Модуль расчётов недоступен")
        broken.set(false)
        ui.onNodeWithText("Назад").performClick()
        ui.waitUntil(7000) { nav.current=="/char/hero?tab=weapons" }
        waitFor("Аделина")
    }
}
