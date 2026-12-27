package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class AdvancementHealthTest {
    private fun obj(raw:String)=WireJson.parseToJsonElement(raw).jsonObject
    private val items=listOf(CatalogueItem(11,9,"A",data=obj("""{"hit_die":"d8"}""")),
        CatalogueItem(12,9,"B",data=obj("""{"hit_die":"d10"}"""))).associateBy { it.id }
    private val sheet=CharacterSheet("DND5",1,obj("""{"values":{
        "lvl":{"level":2,"exp":930,"other":true},"classes":[{"id":11,"level":2}],
        "CON":{"value":{"base":14}},"hp":{"max":{"base":15,"bonuses":[{"value":3}]},
        "current":13,"temp":4,"hitDice":[{"die":"d8","total":1,"used":1}]}}}"""),5)
    private fun plan(raw:String,s:CharacterSheet=sheet,lookup:Map<Long,CatalogueItem> = items)=
        LevelAdvancement(s,obj(raw),lookup,testPolicy(s,lookup))
    private fun hp(plan:LevelAdvancement)=applySheetPatches(plan.sheet.data,
        levelAdvancementPatches(plan))["values"].objectValue()["hp"].objectValue()

    @Test fun averageRollAndManualDoNotDoubleApplyConstitution() {
        val average=plan("""{"classId":11,"exp":930}""")
        assertEquals(7,average.health.gain)
        assertEquals(18,average.health.maximum)
        assertEquals(10,plan("""{"classId":11,"hpMethod":"roll","hpRoll":8}""").health.gain)
        assertEquals(5,plan("""{"classId":11,"hpMethod":"manual"}""").health.gain)
        val changed=hp(plan("""{"classId":11,"hpMethod":"manual","hpManual":"9","exp":930}"""))
        assertEquals(24,changed["max"].objectValue()["base"].number())
        assertEquals(22,changed["current"].number())
        assertEquals(4,changed["temp"].number())
        assertEquals(9,changed["history"].arrayValue().last().objectValue()["gain"].number())
        assertEquals(obj("""{"die":"d8","total":3,"used":1}"""),changed["hitDice"].arrayValue().single())
    }

    @Test fun missingRollAndInvalidManualAmountsCannotCommit() {
        for (fields in listOf("""{"hpMethod":"manual","hpManual":""}""",
            """{"hpMethod":"manual","hpManual":0}""","""{"hpMethod":"manual","hpManual":100}""",
            """{"hpMethod":"roll"}""","""{"hpMethod":"roll","hpRoll":9}""")) {
            val p=plan(fields)
            assertNull(p.health.gain)
            assertFailsWith<IllegalArgumentException> { levelAdvancementPatches(p) }
        }
    }

    @Test fun multiclassPreservesSpentDiceAndFallsBackIfDieUnknown() {
        val s=sheet.copy(data=obj("""{"values":{"lvl":{"level":3},"classes":[{"id":11,"level":2},{"id":12,"level":1}],
            "hp":{"hitDice":[{"die":"d8","total":1,"used":1},{"die":"к8","total":1,"used":1},
            {"die":"d10","total":1,"used":1}]}}}"""))
        val next=plan("""{"classId":12}""",s)
        val pools=advancementDice(next,s.values["hp"].objectValue())
        assertEquals(obj("""{"die":"d8","total":2,"used":2}"""),pools[0])
        assertEquals(obj("""{"die":"d10","total":2,"used":1}"""),pools[1])
        val unknown=next.copy(items=items-11L)
        assertEquals(pools,advancementDice(unknown,s.values["hp"].objectValue()))
    }

    @Test fun repeatableFeatStartsEmptyAndPriorChoicesStayReserved() {
        val hero=sheet.copy(data=obj("""{"values":{"lvl":{"level":3},"classes":[{"id":11,"level":3}],
            "spells":{"tabs":[]},"abilities_feats":[{"id":31,"uid":"a","choices":{"path":["old"]}}]}}"""))
        val feat=CatalogueItem(31,7,"Путь",data=obj("""{"repeatable":true,"category":"general",
            "prereq":{"spellcasting":true},"choices":[{"key":"path","unique_across_takes":true,
            "options":[{"value":"old"},{"value":"new"}]}]}"""))
        val p=plan("""{"classId":11,"asiMode":"feat","featId":31}""",hero,items+(31L to feat))
        assertTrue(p.featIssues(feat).isEmpty())
        assertTrue(p.choices(feat).isEmpty())
        assertTrue(p.featIssues(feat.copy(data=obj("{}"))).isNotEmpty())
        assertTrue(p.featIssues(feat.copy(data=obj("""{"category":"epic_boon"}"""))).isNotEmpty())
        val duplicate=p.copy(input=JsonObject(p.input+("choices" to obj("""{"31":{"path":["old"]}}"""))))
        assertFailsWith<IllegalArgumentException> { levelAdvancementPatches(duplicate) }
        val fresh=p.copy(input=JsonObject(p.input+("choices" to obj("""{"31":{"path":["new"]}}"""))))
        val values=applySheetPatches(hero.data,levelAdvancementPatches(fresh))["values"].objectValue()
        assertEquals(2,values["abilities_feats"].arrayValue().size)
    }

    @Test fun plainChangesOnlyLevelAndExperienceAndStopsAtTwenty() {
        val values=applySheetPatches(sheet.data,levelOnlyPatches(sheet,2700))["values"].objectValue()
        assertEquals(sheet.values-"lvl",values-"lvl")
        assertEquals(obj("""{"level":3,"exp":2700,"other":true}"""),values["lvl"])
        val capped=sheet.copy(data=obj("""{"values":{"lvl":{"level":20}}}"""))
        assertFailsWith<IllegalArgumentException> { levelOnlyPatches(capped,0) }
    }
}
