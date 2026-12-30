package ru.dndshare.preview

import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import ru.dndshare.client.character.DndDerivedValues
import ru.dndshare.client.model.CatalogueItem
import ru.dndshare.client.character.CharacterSheet
import ru.dndshare.client.character.StatDraft
import ru.dndshare.client.character.StatSection
import ru.dndshare.client.character.advancementPolicy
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

    @Test fun legacyConstitutionSurvivesOpeningAndLevelUp() = runBlocking {
        val sheet = CharacterSheet("DND5",1,Json.parseToJsonElement("""{"values":{
            "stats":{"3":3},"CON":{"value":null}
        }}""").jsonObject,1)
        val totals = DndDerivedValues(sheet,emptyMap()).evaluate(SheetEngine)
        val draft = requireNotNull(StatDraft.read(sheet,"CON",StatSection.Ability))
        assertEquals(16,totals.score("CON"))
        assertEquals("16",draft.score.base)
        assertTrue(draft.changes(sheet).isEmpty())
        assertEquals(8,advancementPolicy(sheet,emptyMap(),SheetEngine).gain(8,null))
    }

    @Test fun headerEffectsMatchTheNativeCalculation() = runBlocking {
        val effect = CatalogueItem(42,15,"Покров",data=Json.parseToJsonElement("""{"derived_effects":[
            {"kind":"speed_bonus","value":5,"group":"stride"},
            {"kind":"speed_bonus","value":10,"group":"stride"},
            {"kind":"speed_multiplier","value":1.5},
            {"kind":"check_bonus","scopes":["initiative"],"value":3}
        ]}""").jsonObject)
        val sheet = CharacterSheet("DND5",1,Json.parseToJsonElement("""{"values":{
            "speed":{"base":30},"initiative":{"base":1},
            "states":[{"uid":"ward","effect_id":42}]
        }}""").jsonObject,1)
        val result = DndDerivedValues(sheet,mapOf(42L to effect)).evaluate(SheetEngine)
        assertEquals(60,result.speed())
        assertEquals(listOf("+10 фт","×1,5"),result.armor.speedSources.map { it.mechanic })
        assertEquals(4,result.metrics.initiative)
        assertEquals("+3",result.initiativeSources.single().mechanic)
        assertEquals(effect,result.initiativeSources.single().item)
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
