package ru.dndshare.preview

import android.content.Intent
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.session.targetSheet
import ru.dndshare.client.model.CatalogueItem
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
class ParticipantDefensesTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun npcOverrideBonusAndFloor() = runBlocking {
        val effect=CatalogueItem(51,15,"Покров",data=Json.parseToJsonElement(
            """{"derived_effects":[{"kind":"armor_bonus","value":2},{"kind":"armor_minimum","value":16}]}""").jsonObject)
        for ((base,expected) in listOf(15 to 17,11 to 16)) {
            val snapshot=Json.parseToJsonElement("""{"combatant":{"override":{"ac":$base,"dex":18},
                "effectInstances":[{"uid":"ward","effect_id":51}]},"item":{"combat":{"ac":12}}}""").jsonObject
            val row=targetSheet("bat",snapshot,false,"DEX")
            val resolved=DndDerivedValues(row.sheet,mapOf(51L to effect),npcArmorBase=row.npcArmorBase).evaluate(SheetEngine)
            check(resolved.armor.total==expected) { resolved.armor.toString() }
        }
    }

    @Test fun targetPickerUsesSnapshot() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="participant-defenses")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        ui.waitUntil(20000) { ui.onAllNodesWithText("Аделина").fetchSemanticsNodes().isNotEmpty() }
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/sessions/ritual?view=events"),current,MainActivity::class.java))
        }
        ui.waitUntil(16000) { ui.onAllNodesWithText("Выбрать цель").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Выбрать цель").performScrollTo().performClick()
        for (ac in listOf(13,15)) {
            val label="Класс доспеха $ac"
            ui.waitUntil(16000) { ui.onAllNodesWithContentDescription(label,useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithContentDescription(label,useUnmergedTree=true).assertIsDisplayed()
        }
        ui.onNodeWithText("Летучая мышь").performClick()
        ui.onAllNodesWithText("Выбрать цель").onLast().assertIsEnabled().performClick()
        ui.waitUntil(16000) { ui.onAllNodesWithText("Цель заклинания").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithText("Летучая мышь").assertExists()
    }

    @Test fun sameGoValuesInPartyAndEncounter() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="participant-defenses")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        ui.waitUntil(20000) { ui.onAllNodesWithText("Аделина").fetchSemanticsNodes().isNotEmpty() }
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/sessions/table?view=combat"),current,MainActivity::class.java))
        }
        fun present(matcher:SemanticsMatcher):SemanticsNodeInteraction {
            ui.waitUntil(16000) { ui.onAllNodes(matcher,useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty() }
            return ui.onAllNodes(matcher,useUnmergedTree=true).onFirst()
        }
        fun indicators(ac:Int,perception:Int)=present(hasContentDescription(
            "Класс доспеха $ac, Внимание $perception, Расследование 19"))
        present(hasText("Запас",substring=true)).performClick()
        indicators(18,16).performScrollTo().assertIsDisplayed()
        present(hasContentDescription("Партия и статус сессии")).performClick()
        present(hasText("Участники · 2"))
        indicators(18,16).performScrollTo().performClick()
        present(hasText("Кольчуга")).assertIsDisplayed()
        present(hasText("Щит")).assertIsDisplayed()
        present(hasText("10 +6")).assertIsDisplayed()
        present(hasText("10 +9")).assertIsDisplayed()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        ui.waitUntil(5000) { ui.onAllNodesWithText("КД и пассивные показатели").fetchSemanticsNodes().isEmpty() }
        present(hasText("Руна")).performScrollTo()
        indicators(12,26).performScrollTo().performClick()
        present(hasText("10 +11 + 5 (преимущество)")).assertIsDisplayed()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        ui.waitUntil(5000) { ui.onAllNodesWithText("КД и пассивные показатели").fetchSemanticsNodes().isEmpty() }

        present(hasText("Аделина")).performScrollTo().performTouchInput { click() }
        present(hasText("Назначить цвет")).performClick()
        present(hasContentDescription("Цвет #3b82f6")).assertIsDisplayed()
        present(hasText("Без метки")).assertIsDisplayed()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        present(hasText("Калькулятор ХП")).performClick()
        // Pager neighbours can have an identically named control off screen.
        fun visible(label: String) {
            val controls = ui.onAllNodesWithText(label, useUnmergedTree = true)
            ui.waitUntil(16000) {
                controls.fetchSemanticsNodes().indices.any { controls[it].isDisplayed() }
            }
        }
        visible("Урон")
        visible("Лечение")
    }
}
