package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WeaponInventoryTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun moveSelectedWeaponsAndConfigureAnImportedMagicWeapon() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture") == "weapon-inventory")
        check(ui.activity.packageName == "ru.dndshare.preview.smoke")
        fun visible(matcher: SemanticsMatcher, unmerged: Boolean = false): SemanticsNodeInteraction {
            val node = ui.onAllNodes(matcher, useUnmergedTree = unmerged).onFirst()
            ui.waitUntil(20000) { node.isDisplayed() }
            return node
        }
        fun tap(label: String) = visible(hasText(label) and hasClickAction()).performClick()
        fun bagCell(name: String) =
            visible(hasContentDescription(name, substring = true) and hasClickAction()).performClick()
        visible(hasText("Аделина"))
        ui.runOnUiThread {
            val activity = ui.activity
            activity.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/char/hero?tab=inventory"), activity, MainActivity::class.java))
        }

        bagCell("Клинки разведчика")
        tap("Перенести в оружие")
        visible(hasContentDescription("Количество", substring = true) and hasSetTextAction(), unmerged = true)
            .performTextReplacement("2")
        tap("Перенести")
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("Перенести в оружие", useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        }

        bagCell("Старый рунный клинок")
        tap("Перенести в оружие")
        visible(hasText("Основа оружия"))
        tap("Выбрать")
        visible(hasText("Именная рапира", substring = true) and hasClickAction()).performClick()
        tap("Выбрать основу")
        tap("Перенести")
        ui.waitUntil(20000) {
            ui.onAllNodesWithContentDescription("Старый рунный клинок", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        }
        visible(hasContentDescription("Клинки разведчика", substring = true) and hasClickAction())
    }
}
