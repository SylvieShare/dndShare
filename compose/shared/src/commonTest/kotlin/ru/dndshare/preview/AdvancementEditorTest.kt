package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.characters.*

class AdvancementEditorTest {
    private val sheet = CharacterSheet("DND5", 1,
        Json.parseToJsonElement("""{"values":{"lvl":{"level":2,"exp":930},"classes":[{"id":11,"level":2}]}}""").jsonObject, 5)

    @Test fun switchingHealthModesPreservesManualInputButRequiresAnotherRoll() {
        val manual=nextLevelInput(sheet,initialLevelInput(sheet),"hpManual",JsonPrimitive("9"))
        val roll=nextLevelInput(sheet,manual,"hpMethod",JsonPrimitive("roll"))
        val rolled=nextLevelInput(sheet,roll,"hpRoll",JsonPrimitive(7))
        assertEquals(rolled,nextLevelInput(sheet,rolled,"hpMethod",JsonPrimitive("roll")))
        val back=nextLevelInput(sheet,rolled,"hpMethod",JsonPrimitive("manual"))
        assertEquals("9",back.text("hpManual"))
        assertFalse("hpRoll" in back)
        assertFalse("hpManual" in nextLevelInput(sheet,back,"classId",JsonPrimitive(42)))
    }

    @Test fun differentClassClearsDependentChoicesAndPreservesExperience() {
        val original = initialLevelInput(sheet)
        assertEquals("11", original.text("classId"))
        val withRoll = nextLevelInput(sheet, original, "hpRoll", JsonPrimitive(6))
        val withSpell = nextLevelInput(sheet, withRoll, "spells", JsonArray(listOf(JsonPrimitive(88))))
        val switched = nextLevelInput(sheet, withSpell, "classId", JsonPrimitive(21))
        assertEquals("21", switched.text("classId"))
        assertEquals("930", switched.text("exp"))
        assertFalse("hpRoll" in switched || "spells" in switched)
    }

    @Test fun calculatorReplacesOperatorsAndPreservesTheConfirmedExperienceFloor() {
        assertEquals("8×", calculatorKey("8−", "×"))
        assertEquals("8", calculatorKey("8×", "⌫"))
        assertEquals("0.", calculatorKey("", "."))
        assertEquals("1.2", calculatorKey("1.2", "."))
        val confirmed = JsonObject(initialLevelInput(sheet) + ("exp" to JsonPrimitive(2700)))
        assertEquals("2700", nextLevelInput(sheet, confirmed, "classId", JsonPrimitive(21)).text("exp"))
    }

    @Test fun selectionRespectsLimitAndAllowsReplacement() {
        assertEquals(listOf(2L), toggleSelection(listOf(1L), 2L, 1))
        assertEquals(listOf(1L, 2L), toggleSelection(listOf(1L, 2L), 3L, 2))
        assertEquals(listOf(2L), toggleSelection(listOf(1L, 2L), 1L, 2))
    }
}
