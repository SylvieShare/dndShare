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
class EquipmentSourceTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun nullMagicReferenceKeepsArmorAndOnlyOneActiveCharm() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture") == "equipment-source")
        check(ui.activity.packageName == "ru.dndshare.preview.smoke")
        fun visible(matcher: SemanticsMatcher): SemanticsNodeInteraction {
            val node = ui.onAllNodes(matcher, useUnmergedTree = true).onFirst()
            ui.waitUntil(15000) { node.isDisplayed() }
            return node
        }
        visible(hasText("Аделина")).performTouchInput { click() }
        visible(hasContentDescription("Хиты 21 из 32, временные +2"))
        visible(hasText("15"))
        visible(hasText("КД")).performTouchInput { click() }
        visible(hasText("Броня странника",substring=true))
        visible(hasText("Ловкость не учитывается"))
        visible(hasText("Щит не экипирован"))
    }
}
