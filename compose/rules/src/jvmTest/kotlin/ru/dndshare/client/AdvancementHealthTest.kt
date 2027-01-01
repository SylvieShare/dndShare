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

    @Test fun effectiveCapUsesExistingSourcesEvenOutsideTheLevelPicker() {
        val feature=CatalogueItem(71,3,"Стойкость",data=obj("""{"hp_bonuses":[{"per_level":2}]}"""))
        val hero=sheet.copy(data=obj("""{"values":{"lvl":{"level":2},"classes":[{"id":11,"level":2}],
            "abilities_race":[{"id":71}],"hp":{"max":{"base":15,"bonuses":[{"value":3}]},"current":22,"temp":4}}}"""))
        val level=plan("""{"classId":11,"hpMethod":"manual","hpManual":3}""",hero)
            .copy(sheetItems=mapOf(71L to feature))
        val prepared=prepareAdvancement(level)
        val after=hero.copy(data=applySheetPatches(hero.data,prepared.patches))
        val result=after.values["hp"].objectValue()
        assertEquals(22,level.health.maximum)
        assertEquals(27,prepared.maximum)
        assertEquals(25,result["current"].number())
        assertEquals(4,result["temp"].number())
        assertEquals(18,result["max"].objectValue()["base"].number())
        assertEquals(3,result["history"].arrayValue().last().objectValue()["gain"].number())
        assertEquals(prepared.maximum,DndDerivedValues(after,level.references).tested().hpMaximum())
    }

    @Test fun levelFromZeroClearsSavesOnlyIfHealthReturns() {
        for (penalty in listOf(0,-50)) {
            val hero=sheet.copy(data=obj("""{"values":{"lvl":{"level":2},"classes":[{"id":11,"level":2}],
                "hp":{"current":0,"max":{"base":10,"bonuses":[{"value":$penalty}]},"ds_failure":1,"ds_success":2}}}"""))
            val result=hp(plan("""{"classId":11,"hpMethod":"manual","hpManual":3}""",hero))
            assertEquals(if(penalty==0) 3 else 0,result["current"].number())
            assertEquals(if(penalty==0) 0 else 1,result["ds_failure"].number())
            assertEquals(if(penalty==0) 0 else 2,result["ds_success"].number())
        }
    }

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

    @Test fun repeatableFeatAwardsAnIndependentBonusAtTheNextLevel() {
        val hero=sheet.copy(data=obj("""{"values":{"lvl":{"level":7},"classes":[{"id":11,"level":7}],
            "hp":{"current":50,"max":{"base":50},"hitDice":[{"die":"d8","total":7,"used":3}]},
            "STR":{"value":{"base":12,"bonuses":[{"value":1,"sourceFeatKey":"feat:first"}]}},
            "abilities_feats":[{"id":7,"uid":"first"}]}}"""))
        val feat=CatalogueItem(7,7,"Сила",data=obj("""{"repeatable":true,"asi":[{"ability":1,"bonus":1}]}"""))
        val records=items+(7L to feat)
        val choice=plan("""{"classId":11,"asiMode":"feat","featId":7}""",hero,records)
        val next=hero.copy(data=applySheetPatches(hero.data,levelAdvancementPatches(choice)))
        val rows=next.values["abilities_feats"].arrayValue().map { it.jsonObject }
        assertEquals(2,rows.size)
        val added=rows.single { it.text("uid")!="first" }.text("uid")
        assertTrue(added.isNotBlank())
        val sources=next.values["STR"].objectValue()["value"].objectValue()["bonuses"].arrayValue()
        assertEquals(setOf("feat:first","feat:$added"),sources.map { it.objectValue().text("sourceFeatKey") }.toSet())
        assertEquals(14,next.statScore("STR"))
        val removed=removeOwnedFeature(next,FeatureSection.Feat,rows.single { it.text("uid")=="first" },records,HandbookMetadata())
        assertEquals(13,next.copy(data=applySheetPatches(next.data,removed)).statScore("STR"))
    }

    @Test fun plainChangesOnlyLevelAndExperienceAndStopsAtTwenty() {
        val values=applySheetPatches(sheet.data,levelOnlyPatches(sheet,2700))["values"].objectValue()
        assertEquals(sheet.values-"lvl",values-"lvl")
        assertEquals(obj("""{"level":3,"exp":2700,"other":true}"""),values["lvl"])
        val capped=sheet.copy(data=obj("""{"values":{"lvl":{"level":20}}}"""))
        assertFailsWith<IllegalArgumentException> { levelOnlyPatches(capped,0) }
    }
}
