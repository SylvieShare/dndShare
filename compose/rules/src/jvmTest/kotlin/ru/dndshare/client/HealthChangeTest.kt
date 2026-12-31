package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class HealthChangeTest {
    private fun sheet(current:Int=10,temp:Int=3) = CharacterSheet("DND5",1,
        WireJson.parseToJsonElement("""{"values":{"hp":{"current":$current,"temp":$temp,"max":{"base":12,"bonuses":[]}}}}""").jsonObject,3)

    @Test fun onlyReturningToPositiveHpClearsDeathSaves() {
        val hero=CharacterSheet("DND5",1,WireJson.parseToJsonElement(
            """{"values":{"hp":{"current":0,"temp":2,"ds_success":1,"ds_failure":3,"max":12,"extra":"kept"}}}""").jsonObject,3)
        fun after(op:HealthOperation):JsonObject {
            val change=assertNotNull(hero.healthChange(op,5,12))
            return applySheetPatches(hero.data,change.patches)["values"].objectValue()["hp"].objectValue()
        }
        val shield=after(HealthOperation.Temporary)
        assertEquals(1,shield["ds_success"].number())
        assertEquals(3,shield["ds_failure"].number())
        val healed=after(HealthOperation.Heal)
        assertEquals(0,healed.getValue("ds_success").number())
        assertEquals(0,healed.getValue("ds_failure").number())
        assertEquals(5,healed["current"].number())
        assertEquals(2,healed["temp"].number())
        assertEquals("kept",healed.text("extra"))
    }

    @Test fun calculatorMatchesChronicleExamples() {
        val change=assertNotNull(sheet().healthChange(HealthOperation.Damage,8,12))
        val event=change.metadata("table").single()["events"].arrayValue().single().jsonObject
        assertEquals("Получен урон: 8",event.text("action"))
        assertEquals("hp_changed",event.text("type"))
        assertEquals("table",event.text("sessionUuid"))
        assertEquals("public",event.text("visibility"))
        assertTrue(event.text("clientActionId").isNotBlank())
        assertEquals(WireJson.parseToJsonElement("""{"kind":"damage","amount":8,"applied":8,"absorbed":3,
            "before":{"current":10,"temp":3,"max":12},"after":{"current":5,"temp":0,"max":12}}"""),event["data"])
        assertTrue(change.metadata(null).isEmpty())
        val result=applySheetPatches(sheet().data,change.patches)["values"].objectValue()["hp"].objectValue()
        assertEquals(5,result["current"].number())
        assertEquals(0,result["temp"].number())
        assertEquals(3,sheet(2,1).healthChange(HealthOperation.Damage,10,12)?.applied)
        assertEquals(2,sheet().healthChange(HealthOperation.Heal,10,12)?.applied)
        assertEquals(17,sheet().healthChange(HealthOperation.Heal,Int.MAX_VALUE,17)?.current)
        assertNull(sheet(0,0).healthChange(HealthOperation.Damage,5,12))
        assertNull(sheet(12).healthChange(HealthOperation.Heal,1,12))
        assertNull(sheet().healthChange(HealthOperation.Temporary,Int.MAX_VALUE,12))
        assertTrue(assertNotNull(sheet().healthChange(HealthOperation.Temporary,3,12)).metadata("s").isEmpty())
    }

    @Test fun staleUnpatchedPoolCannotBePublished() {
        val hit=assertNotNull(sheet().healthChange(HealthOperation.Damage,2,12))
        assertEquals(2,hit.absorbed)
        assertEquals(1,hit.patches.size)
        val edit=createSheetEdit(sheet().data,hit.patches,hit.metadata("s"))
        assertNull(rebaseSheetEdit(edit,sheet(9).data))
        assertEquals(edit.metadata,rebaseSheetEdit(edit,sheet().data)?.metadata)
    }

    @Test fun legacyHealthSourcesAreDistinguishedFromManualBonuses() {
        val hero=sheet().copy(data=WireJson.parseToJsonElement("""{"values":{"hp":{
          "history":[{"kind":"level","className":"Бард","gain":12}],
          "max":{"base":12,"bonuses":[
            {"name":"Стойкость","source":{"sourceId":"abilities:abilities_class"},"value":3},
            {"name":"База без истории","value":-1},
            {"title":"Защита","source":{"sourceId":"abilities:magic","category":"item"},"value":2},
            {"title":"Дар","source_label":"Знак","value":1}
          ]}}}}""").jsonObject)
        val derived=DndDerivedValues(hero,emptyMap())
        val history=derived.healthHistory()
        assertFalse(history.any { it.untracked })
        assertEquals(listOf("Способность","Ручной бонус","Предмет","Знак"),history.drop(1).map { it.source })
        assertEquals(derived.hpMaximum(),history.sumOf { it.amount })
    }

    @Test fun historyKeepsRecordedLevelsAndSeparatesUntrackedAndOwnedBonuses() {
        val source=CatalogueItem(7,3,"Стойкость",data=WireJson.parseToJsonElement(
            """{"hp_bonuses":[{"title":"За уровень","per_level":2}]}""").jsonObject)
        val hero=sheet().copy(data=WireJson.parseToJsonElement("""{"values":{"lvl":{"level":2},"abilities_race":[{"id":7}],
            "hp":{"max":{"base":12,"bonuses":[{"name":"Дар","value":3}]},
            "history":[{"kind":"level","className":"Бард","classLevel":1,"level":1,"gain":8},{"kind":"manual","gain":1}]}}}""").jsonObject)
        val derived=DndDerivedValues(hero,mapOf(7L to source))
        val history=derived.healthHistory()
        assertEquals(listOf(8,1,3,3,4),history.map { it.amount })
        assertEquals("Бард · 1 ур.",history.first().label)
        assertEquals("База без истории",history[2].label)
        assertEquals(listOf(history[2]),history.filter { it.untracked })
        assertEquals(source,history.last().item)
        assertEquals(derived.hpMaximum(),history.sumOf { it.amount })
        assertEquals(12,DndDerivedValues(sheet(),emptyMap()).healthHistory().single().amount)
    }
}
