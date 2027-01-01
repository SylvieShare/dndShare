package ru.dndshare.client.character

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

class RollSourcesTest {
    private fun json(raw: String) = Json.parseToJsonElement(raw).jsonObject
    private val armor = CatalogueItem(51, 12, "Кольчуга", data = json("""{"armor":{"base":16},"stealth_disadvantage":true}"""),
        iconImageUrl = "/api/storage/images/51")
    private val focus = CatalogueItem(42, 15, "Грация", data = json("""{"derived_effects":[
        {"kind":"ability_bonus","ability_ids":[2],"value":2},
        {"kind":"skill_bonus","skill_ids":[3],"value":3},
        {"kind":"skill_bonus","only_without_proficiency":true,"value":7},
        {"kind":"roll_mode","skill_ids":[3],"mode":"advantage"},
        {"kind":"roll_bonus","scopes":["ability_check"],"formula":"1d4"}
    ]}"""))
    private val sheet = CharacterSheet("DND5",1,json("""{"values":{
        "items":{"equipped":[{"item_id":51}]},
        "states":[{"uid":"focus","effect_id":42}],
        "DEX":{"value":{"base":12,"bonuses":[{"title":"Опыт","value":1}]},
            "skills":{"3":{"bonuses":[{"name":"Тренировка","value":1}]}}}
    }}"""),1)
    private fun skill(id: Long) = SheetRollRequest("Своё название","skill_check",2,skill=id,proficiencyRank=1)

    @Test fun headerUsesOnlySourcesSelectedByTheEngine() {
        val effect = focus.copy(data = json("""{"derived_effects":[
            {"kind":"speed_bonus","value":5,"group":"stride"},
            {"kind":"speed_bonus","value":10,"group":"stride"},
            {"kind":"speed_multiplier","value":1.5},
            {"kind":"check_bonus","scopes":["initiative"],"value":2},
            {"kind":"check_bonus","scopes":["initiative"],"value":3}
        ]}"""))
        val defense = DefenseValue(0,-1,-1,16,0,0,emptyList(),10,16,MovementValue(listOf(1),2,5))
        val metrics = SheetMetrics(emptyMap(),4,2,20,30,defense,RestPolicy(0,0,emptyMap()),listOf(0,4))
        val body = armor.copy(data = json("""{"armor":{"ac":16},"strength_required":15}"""))
        val view = DndDerivedValues(sheet,mapOf(42L to effect,51L to body),calculated=SheetTotals(metrics,emptyMap()))
        assertEquals(listOf("−10 фт","−5 фт","+10 фт","×1,5"),view.armor.speedSources.map { it.mechanic })
        assertEquals("Кольчуга · требуется Сила 15",view.armor.speedSources.first().label)
        assertEquals(listOf(body,null,effect,effect),view.armor.speedSources.map { it.item })
        assertEquals(RollSource("Грация","+4",effect),view.initiativeSources.single())
    }

    @Test fun proficiencyRollUsesOnlyTheProjectedBonusAndExplicitMode() {
        val defense=DefenseValue(-1,-1,-1,13,0,0,emptyList(),0,13)
        val metrics=SheetMetrics(emptyMap(),0,5,20,30,defense,RestPolicy(0,0,emptyMap()))
        val view=DndDerivedValues(sheet,mapOf(42L to focus,51L to armor),calculated=SheetTotals(metrics,emptyMap()))
        val request=view.proficiencyRoll()
        assertTrue(request.isProficiencyRoll)
        assertFalse(request.repeatable)
        assertTrue(view.modeSources(request).isEmpty())
        assertEquals(17,rollSheet(request,view,natural=listOf(12)).total)
        assertEquals(23,rollSheet(request,view,"advantage",listOf(10,18)).total)
        assertFailsWith<IllegalArgumentException>{prepareD20Roll(request.copy(bonus=4),view)}
    }

    @Test fun stealthFollowsTheDictionaryEvenForRenamedSkills() {
        for (stealth in listOf(3L, 4L)) {
            val meta = if (stealth == 3L) HandbookMetadata() else HandbookMetadata(suggests = mapOf(
                "15" to listOf(Suggest(52,15,"Скрытность",userId=1), Suggest(3,15,"Ловкость рук"), Suggest(4,15,"Скрытность"))))
            val d = DndDerivedValues(sheet, mapOf(51L to armor), meta)
            assertEquals("disadvantage", d.rollMode(skill(stealth)))
            assertEquals("normal", d.rollMode(skill(7L - stealth)))
            assertEquals("advantage", d.rollMode(skill(stealth).copy(manualMode="advantage")))
            assertEquals(armor, d.modeSources(skill(stealth)).single().item)
            assertEquals("disadvantage", prepareD20Roll(skill(stealth), d).mode)
            assertEquals("normal", prepareD20Roll(skill(7L - stealth), d).mode)
        }
    }

    @Test fun includeBothOpposingModesAndOnlyApplicableModifiers() {
        val d = DndDerivedValues(sheet, mapOf(51L to armor, 42L to focus))
        val request = skill(3)
        val rows = d.statSources(request,"DEX","3")
        assertEquals("normal", d.rollMode(request))
        assertEquals(ResolvedRollMode("normal", cancelled = true), d.resolvedRollMode(request))
        assertEquals(ResolvedRollMode("normal"), d.resolvedRollMode(skill(4)))
        for (manual in listOf("normal", "advantage", "disadvantage")) {
            assertEquals(ResolvedRollMode(manual), d.resolvedRollMode(request.copy(manualMode = manual)))
        }
        assertEquals(ResolvedRollMode("normal", cancelled = true),
            resolveRollMode("auto", listOf("advantage", "disadvantage", "advantage")))
        assertEquals(setOf("advantage", "disadvantage"), rows.map { it.mode }.filter { it.isNotBlank() }.toSet())
        assertEquals(setOf("+2 к характеристике", "+3 к навыку", "Преимущество", "+ 1d4 к броску"),
            rows.filter { it.item == focus }.map { it.mechanic }.toSet())
        assertEquals(1, rows.single { it.label == "Тренировка" }.adjustment)
        assertEquals(3, rows.single { it.item == focus && it.mechanic == "+3 к навыку" }.adjustment)
        assertEquals(4, rows.sumOf { it.adjustment ?: 0 })
        assertTrue(rows.any { it.label == "Опыт" && it.mechanic == "+1 к характеристике" })
        val key = assertNotNull(rows.single { it.mechanic == "+ 1d4 к броску" }.bonusKey)
        assertEquals(1, prepareD20Roll(request, d).bonusDice.size)
        assertTrue(prepareD20Roll(request.copy(excludedBonuses=listOf(key)), d).bonusDice.isEmpty())
        assertFalse(d.statSources(skill(4),"DEX","4").any { it.mechanic.contains("к навыку") })
    }
}
