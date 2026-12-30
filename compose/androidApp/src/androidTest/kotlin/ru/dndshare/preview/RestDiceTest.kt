package ru.dndshare.preview

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RestDiceTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun individualDieSurvivesReopeningBeforeCompletion() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture") == "rest-single")
        check(ui.activity.packageName == "ru.dndshare.preview.smoke")
        fun visible(matcher: SemanticsMatcher): SemanticsNodeInteraction {
            val node = ui.onAllNodes(matcher, useUnmergedTree = true).onFirst()
            ui.waitUntil(15000) { node.isDisplayed() }
            return node
        }
        fun tap(label: String) = visible(hasText(label)).performTouchInput { click() }
        tap("Аделина")
        visible(hasContentDescription("Хиты 28 из 29, временные +2"))
        visible(hasContentDescription("Настройки листа")).performTouchInput { click() }
        tap("Отдых")
        tap("Короткий отдых")
        tap("Бросить d8")
        visible(hasText("Восстановлено за отдых"))
        visible(hasText("Хиты полные. Кости тратить не нужно."))
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        tap("Короткий отдых")
        visible(hasText("Восстановлено за отдых"))
        tap("Завершить отдых")
        visible(hasText("Изменения записаны в лист."))
        tap("Готово")
        tap("Короткий отдых")
        visible(hasText("Хиты полные. Кости тратить не нужно."))
        ui.onAllNodesWithText("Восстановлено за отдых").assertCountEquals(0)
    }

    @Test fun stopAtFullThenRestoreAcrossPools() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture") == "rest-dice")
        check(ui.activity.packageName == "ru.dndshare.preview.smoke")
        fun visible(matcher: SemanticsMatcher): SemanticsNodeInteraction {
            val node = ui.onAllNodes(matcher, useUnmergedTree = true).onFirst()
            ui.waitUntil(15000) { node.isDisplayed() }
            return node
        }
        fun tap(label: String) = visible(hasText(label)).performTouchInput { click() }
        tap("Аделина")
        visible(hasContentDescription("Хиты 28 из 29, временные +2"))
        visible(hasContentDescription("Настройки листа")).performTouchInput { click() }
        tap("Отдых")
        tap("Короткий отдых")
        tap("Несколько")
        repeat(2) { visible(hasContentDescription("d8 · 2 из 2 +1")).performTouchInput { click() } }
        tap("Отдохнуть")
        visible(hasText("Изменение хитов"))
        tap("Готово")
        tap("Короткий отдых")
        visible(hasText("Хиты полные. Кости тратить не нужно."))
        tap("Отмена")
        tap("Длинный отдых")
        visible(hasText("1 → 2 из 2"))
        visible(hasText("0 → 1 из 2"))
        tap("Отдохнуть")
        visible(hasText("Изменения записаны в лист."))
        visible(hasText("1 → 2 из 2"))
        visible(hasText("0 → 1 из 2"))
        tap("Готово")
        tap("Длинный отдых")
        visible(hasText("1 → 2 из 2"))
        ui.onAllNodesWithText("0 → 1 из 2").assertCountEquals(0)
    }
}
