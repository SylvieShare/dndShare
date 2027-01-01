package ru.dndshare.client.character

import kotlinx.serialization.json.*
import kotlin.test.*

class DndConditionsTest {
    @Test fun customLevelsAndUnrelatedFieldsSurviveChangingExhaustion() {
        val raw = Json.parseToJsonElement("""{"max":"8","level":4,"effects":["Туман"],"origin":"Рана"}""").jsonObject
        val status = DndExhaustion.read(raw)
        assertEquals(8, status.maximum)
        assertEquals("Туман", status.description(0,"2014"))
        assertEquals("Скорость уменьшена вдвое", status.description(1,"2014"))
        assertEquals("−4 к тестам d20; скорость −10 фт.", status.description(1,"2024"))
        assertEquals("Смерть", status.description(5,"2024"))
        val leveled = status.withLevel(5)
        assertEquals(JsonObject(raw + ("level" to JsonPrimitive(5))), leveled.document)
        val configured = leveled.withMaximum(2).withDescription(1,"Проклятие")
        assertEquals(2,configured.level)
        assertEquals(JsonPrimitive("Рана"),configured.document["origin"])
        assertEquals("Проклятие",configured.description(1,"2014"))
        assertEquals("Скорость уменьшена вдвое",configured.withDescription(1,"").description(1,"2014"))
    }

    @Test fun sheetCountUsesTheExistingInspirationFieldAndDoesNotCountInactiveConditions() {
        for (value in listOf(JsonPrimitive(true),JsonPrimitive(1),JsonPrimitive("2"))) {
            assertTrue(inspirationActive(value))
        }
        for (value in listOf(JsonNull,JsonPrimitive(false),JsonPrimitive("0"),JsonPrimitive(-1))) {
            assertFalse(inspirationActive(value))
        }
        val values = Json.parseToJsonElement("""{"states":[{"uid":"abc"}],"exhaustion":{"level":2},"inspiration":true}""").jsonObject
        assertEquals(3,values.dndConditionCount())
        assertEquals("inspiration",DndCondition.Inspiration.patch(JsonPrimitive(false)).path.last().jsonPrimitive.content)
    }

    @Test fun changingTheLevelFeedsTheExistingModernSpeedRollAndRestRules() {
        val raw = Json.parseToJsonElement("""{"values":{"speed":{"base":30},"hp":{"current":11,"max":20},"exhaustion":{"level":2,"max":8,"effects":["Туман"],"origin":"Рана"},"inspiration":"1"}}""").jsonObject
        val sheet = CharacterSheet("DND5",1,raw,1,sourceVersion = "2024")
        val edited = DndExhaustion.read(sheet.values["exhaustion"]).withLevel(3)
        val changed = sheet.copy(data = applySheetPatches(raw,listOf(DndCondition.Exhaustion.patch(edited.document))))
        val derived = DndDerivedValues(changed,emptyMap()).tested()
        assertEquals(15,derived.speed())
        val roll = prepareD20Roll(SheetRollRequest("Проверка","ability_check",bonus = 4),derived)
        assertEquals(-2,roll.flat)
        val rested = applySheetPatches(changed.data,prepareRest(derived,"long").changes)["values"].objectValue()
        val previous = DndExhaustion.read(rested["exhaustion"])
        assertEquals(2,previous.level)
        assertEquals(edited.withLevel(2).document,previous.document)
        assertTrue(DndCondition.Inspiration.active(rested))
    }
}
