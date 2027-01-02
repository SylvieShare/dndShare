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
class CatalogueInstanceTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun editSchemaFieldOnAnOwnedCatalogueItem() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture") == "inventory-instance")
        check(ui.activity.packageName == "ru.dndshare.preview.smoke")
        fun visible(matcher: SemanticsMatcher, unmerged: Boolean = false): SemanticsNodeInteraction {
            val node = ui.onAllNodes(matcher, useUnmergedTree = unmerged).onFirst()
            ui.waitUntil(20000) { node.isDisplayed() }
            return node
        }
        visible(hasText("Аделина"))
        ui.runOnUiThread {
            val activity = ui.activity
            activity.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/char/hero?tab=inventory"), activity, MainActivity::class.java))
        }
        visible(hasContentDescription("Верёвка пеньковая", substring = true) and hasClickAction()).performClick()
        visible(hasText("Изменить") and hasClickAction()).performClick()
        visible(hasContentDescription("Длина, фт.") and hasSetTextAction(), unmerged = true)
            .performTextReplacement("30")
        visible(hasText("Сохранить") and hasClickAction()).performClick()
        visible(hasText("Верёвка пеньковая · 30 фт."), unmerged = true)
    }
}
