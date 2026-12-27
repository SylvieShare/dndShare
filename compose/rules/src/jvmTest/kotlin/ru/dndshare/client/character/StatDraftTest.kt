package ru.dndshare.client.character

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

class StatDraftTest {
    private val raw=Json.parseToJsonElement("""{"values":{
        "lvl":{"level":5},"WIS":{"value":{"base":12,"bonuses":[{"readonly":true,"value":2,"source":"feat"}]},
        "skills":{"10":{"up":1,"roll_mode":"normal","bonuses":[1]},"extra":{"override_title":"Искатель","up":1}}},
        "states":[{"uid":"focus","effect_id":42}],"abilities_feats":[{"id":7}],
        "hp":{"max":{"base":15,"bonuses":[1]}},"initiative":{"use_dex":true},"speed":{"base":30},
        "spells":{"tabs":[{"key":"druid","casting_ability":5,"spells":[{"key":"light","id":13}]}]}
    }}""").jsonObject
    private val sheet=CharacterSheet("DND5",1,raw,1)
    private fun item(id:Long,type:Long,source:String)=CatalogueItem(id,type,"Тест",data=Json.parseToJsonElement(source).jsonObject)
    private val items=listOf(item(13,5,"{}"),item(7,7,"""{"hp_bonuses":[{"per_level":1}],"derived_effects":[
        {"kind":"skill_bonus","only_without_proficiency":true,"proficiency_multiplier":0.5},
        {"kind":"save_proficiency","ability_ids":[5]},
        {"kind":"save_bonus","only_without_proficiency":true,"value":10}]}"""),
        item(42,15,"""{"derived_effects":[{"kind":"ability_bonus","ability_ids":[5],"value":2},
        {"kind":"roll_mode","mode":"advantage","skill_ids":[10]}]}""")).associateBy { it.id }

    @Test fun projectedTotalsUseTheSameStatAndRoll() {
        val d=DndDerivedValues(sheet,items).tested()
        val stat=d.metrics.stats.getValue("WIS")
        assertEquals(16,stat.total)
        assertEquals(7,stat.skills.getValue("10").total)
        assertEquals(22,stat.skills.getValue("10").passive)
        val passive=d.passiveChecks()
        assertEquals(listOf(10L,9L),passive.map { it.skill })
        assertEquals(5,passive.first().adjustment)
        assertSame(stat.skills.getValue("10"),passive.first().score)
        assertEquals(4,stat.skills.getValue("11").total)
        assertEquals(6,stat.save.total)
        assertEquals(1,stat.save.rank)
        assertEquals(16,d.score("WIS"))
        assertEquals(14,d.calculated!!.spells.getValue("light").save)
        assertEquals(21,d.hpMaximum())
        val roll=d.checks("WIS").skills.single { it.skill==10L }
        val prepared=prepareD20Roll(roll,d)
        assertEquals(7,prepared.flat)
        assertEquals("normal",prepared.mode)
        assertEquals("advantage",prepareD20Roll(roll,d,"auto").mode)
        val next=sheet.copy(data=applySheetPatches(raw,listOf(SheetPatch(path=sheetPath("values","states"),value=JsonArray(emptyList())))))
        val after=DndDerivedValues(next,items).tested()
        assertEquals(14,after.score("WIS"))
        assertEquals(16,after.metrics.stats.getValue("WIS").skills.getValue("10").passive)
        assertEquals(13,after.calculated!!.spells.getValue("light").save)
        assertEquals(7,prepared.flat)
    }

    @Test fun rankBonusAndTitleStayLocalToTheEditedSkill() {
        val draft=StatDraft.read(sheet,"WIS",StatSection.Skill,"10")!!
        assertTrue(draft.changes(sheet).isEmpty())
        assertFailsWith<IllegalArgumentException>{ draft.changes(sheet,true) }
        val changes=draft.edit(title="Следопыт",rank=2,score=draft.score.add().adjust(1){edit("Туман","-2")}).changes(sheet)
        assertEquals(sheetPath("values","WIS","skills","10"),changes.single().path)
        val updated=sheet.copy(data=applySheetPatches(raw,changes))
        val skill=updated.values["WIS"].objectValue()["skills"].objectValue()["10"].objectValue()
        assertEquals("normal",skill.text("roll_mode"))
        assertEquals(2,skill["up"].number())
        assertEquals(-1,skill["bonuses"].bonusTotal())
        assertEquals("Следопыт",skill.text("override_title"))
        assertFailsWith<IllegalStateException>{ draft.changes(updated) }
        val remove=StatDraft.read(updated,"WIS",StatSection.Skill,"extra")!!.changes(updated,true)
        val next=updated.copy(data=applySheetPatches(updated.data,remove))
        assertEquals(setOf("10"),next.values["WIS"].objectValue()["skills"].objectValue().keys)
    }

    @Test fun lockedBonusesSurviveEditingAndInvalidValuesDoNotCommit() {
        val base=StatDraft.read(sheet,"WIS",StatSection.Ability)!!
        assertFailsWith<IllegalArgumentException>{ base.score.remove(0) }
        assertFalse(base.edit(score=base.score.base("-1")).valid)
        val save=StatDraft.read(sheet,"WIS",StatSection.Save)!!
        val change=base.edit(score=base.score.base("14")).changes(sheet)+save.edit(rank=1,score=save.score.add().adjust(0){edit("Плащ","2")}).changes(sheet)
        val edited=sheet.copy(data=applySheetPatches(raw,change))
        assertEquals(16,edited.statScore("WIS"))
        assertEquals(9,DndDerivedValues(edited,items).tested().checks("WIS").save.bonus)
        assertEquals(JsonPrimitive(true),edited.values["WIS"].objectValue()["save_up"])
    }
}
