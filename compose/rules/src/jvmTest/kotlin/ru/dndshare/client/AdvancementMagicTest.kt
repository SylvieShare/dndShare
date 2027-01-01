package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class AdvancementMagicTest {
    private fun obj(s:String)=WireJson.parseToJsonElement(s).jsonObject
    private fun item(id:Long,type:Long,data:String)=CatalogueItem(id,type,"Item $id",data=obj(data))
    private val job=item(1,9,"""{"hit_die":"d8","caster_progression":"full","spellcasting":{"ability":5,
        "known_progression":[{"level":2,"spells":3,"cantrips":1}],"allowed_schools":[1],
        "unrestricted_progression":[{"level":1,"count":1}]}}""")
    private val hero=CharacterSheet("DND5",1,obj("""{"values":{"lvl":{"level":1},"classes":[{"id":1,"level":1}],
        "spells":{"tabs":[{"key":"custom","class_item_id":1,"mode":"known","spells":[
            {"id":10,"key":"cantrip"},{"id":11,"key":"first"}]}],
            "slot_pools":{"long_rest":[{"level":1,"total":2,"used":1}]},
            "grants":[{"id":14,"key":"source","tab_key":"custom","counts_as_known":true}]}}}"""),1)
    private val rows=(10L..16L).map { id ->
        item(id,5,"""{"lvl":${if(id==10L) 0 else 1},"classes":[${if(id==16L) 2 else 1}],"schoolId":${if(id in 14L..15L) 2 else 1}}""")
    }
    private fun plan(input:String,extra:List<CatalogueItem> = emptyList(),sheet:CharacterSheet=hero):LevelAdvancement {
        val items=(rows+job+extra).associateBy { it.id }
        return LevelAdvancement(sheet,obj(input),items,testPolicy(sheet,items))
    }

    @Test fun replacementPreservesOpaqueRowsAndSpentSlots() {
        val mixed=hero.copy(data=obj("""{"values":{"lvl":{"level":1},"classes":[{"id":1,"level":1}],
            "spells":{"tabs":[null,"archive",{"key":"custom","class_item_id":1,"mode":"known","spells":[
              {"id":10,"key":"cantrip","custom":true},{"id":11,"key":"first"}]},{"key":"manual","spells":[{"id":11,"key":"own"}]}],
            "slot_pools":{"long_rest":[null,{"level":1,"total":2,"used":1,"note":"saved"},"legacy",{"future":true}],
                "short_rest":[{"level":2,"total":0,"note":"custom"}],"custom":{"x":2}},
            "grants":[null,{"id":14,"key":"source","tab_key":"custom","counts_as_known":true}]}}}"""))
        val before=mixed.values["spells"].objectValue()
        val p=plan("""{"advance":true,"spells":[10,12,13]}""",sheet=mixed)
        val patches=levelAdvancementPatches(p)
        val next=applySheetPatches(mixed.data,patches)
        val after=next["values"].objectValue()["spells"].objectValue()
        val tabs=after["tabs"].arrayValue()
        assertEquals(before["tabs"].arrayValue().take(2),tabs.take(2))
        assertEquals(before["tabs"].arrayValue().last(),tabs.last())
        val spells=tabs[2].jsonObject["spells"].arrayValue()
        assertEquals(listOf(10L,12L,13L),spells.map { it.referenceId() })
        assertEquals(before["tabs"].arrayValue()[2].jsonObject["spells"].arrayValue().first(),spells.first())
        assertEquals(before["grants"],after["grants"])
        assertEquals(obj("""{"long_rest":[null,{"level":1,"total":3,"used":1,"note":"saved"},"legacy",{"future":true}],
            "short_rest":[{"level":2,"total":0,"note":"custom"}],"custom":{"x":2}}"""),after["slot_pools"])
        val step=sheetHistoryStep(mixed.data,patches)
        assertEquals(mixed.data,applySheetPatches(next,historyEdit(step,next,false).patches))
    }

    @Test fun countedGrantsUseTheExistingTabAndReplacementIsSeparate() {
        val p=plan("""{"advance":true,"spells":[10,12,13]}""")
        assertEquals(1,p.magic.allowance(false))
        assertEquals(0,p.magic.remaining(false))
        assertFalse(p.magic.canReplace(0))
        assertTrue(p.magic.canReplace(1))
        assertTrue(p.magic.errors().isEmpty())
        for (id in 14L..16L) assertTrue(p.magic.eligibility(p.items[id]).isNotEmpty())
        val values=applySheetPatches(hero.data,levelAdvancementPatches(p))["values"].objectValue()
        val book=values["spells"].objectValue()
        val tab=book["tabs"].arrayValue().single().jsonObject
        assertEquals("custom",tab.text("key"))
        assertEquals("cantrip",tab["spells"].arrayValue().first().jsonObject.text("key"))
        assertEquals(listOf(10L,12L,13L),tab["spells"].arrayValue().map { it.referenceId() })
        assertEquals(obj("""{"level":1,"total":3,"used":1}"""),book["slot_pools"].objectValue()["long_rest"].arrayValue().single())
        for (bad in listOf("[10]","[11]","[10,11,12,13]","[10,11,14]","[10,11,15]","[10,11,16]"))
            assertTrue(p.copy(input=obj("""{"spells":$bad}""")).magic.errors().isNotEmpty(),bad)
    }

    @Test fun newGrantsUnlockDependentAbilitiesInPreviewAndCommit() {
        val parent=item(21,4,"""{"class_ids":[1],"level":2,"ability_selection":{"counts":[{"level":2,"count":1}]}}""")
        val child=item(22,4,"""{"selection_parent_id":21,"level":2,"selection_requirements":{"spells":[13]}}""")
        val caster=job.copy(data=JsonObject(job.data+("granted_spells" to JsonArray(listOf(
            obj("""{"level":1,"spell":12}"""),obj("""{"level":2,"spell":13}"""))))))
        val p=plan("""{"advance":true,"selections":{"21":[22]}}""",listOf(parent,child,caster))
        assertTrue(selectedAbilityEligibility(child,parent,p.preview).isEmpty())
        val grant=p.newSpellGrants.single()
        assertEquals(13L,grant.referenceId())
        assertEquals("custom",grant.text("tab_key"))
        val result=applySheetPatches(hero.data,levelAdvancementPatches(p))["values"].objectValue()
        assertEquals(listOf(21L,22L),result["abilities_class"].arrayValue().map { it.referenceId() })
        assertTrue(grant in result["spells"].objectValue()["grants"].arrayValue())
        val blocked=p.copy(items=p.items+(job.id to job))
        assertTrue(selectedAbilityEligibility(child,parent,blocked.preview).isNotEmpty())
        assertFailsWith<IllegalArgumentException> { levelAdvancementPatches(blocked) }
    }

    @Test fun spellLearnedInTheDraftUnlocksTheDependentAbilityAtTheSameLevel() {
        val parent=item(21,4,"""{"class_ids":[1],"level":2,"ability_selection":{"counts":[{"level":2,"count":1}]}}""")
        val child=item(22,4,"""{"selection_parent_id":21,"level":2,"selection_requirements":{"spells":[13]}}""")
        val p=plan("""{"advance":true,"spells":[10,11,13],"selections":{"21":[22]}}""",listOf(parent,child))
        assertTrue(selectedAbilityEligibility(child,parent,p.sheet).isNotEmpty())
        assertTrue(selectedAbilityEligibility(child,parent,p.preview).isEmpty())
        val values=applySheetPatches(p.sheet.data,levelAdvancementPatches(p))["values"].objectValue()
        assertEquals(listOf(21L,22L),values["abilities_class"].arrayValue().map { it.referenceId() })
        val retained=values["spells"].objectValue()["tabs"].arrayValue().single().objectValue()["spells"].arrayValue()
        assertEquals("first",retained.single { it.referenceId()==11L }.objectValue().text("key"))
        assertTrue(p.sheet.values["abilities_class"].arrayValue().isEmpty())
    }

    @Test fun onlyTheOwningClassRaisesTheSelectionLimit() {
        val other=item(2,9,"""{"hit_die":"d10"}""")
        val parent=item(21,4,"""{"class_ids":[1],"ability_selection":{"counts":[{"level":1,"count":1},{"level":2,"count":2}]}}""")
        val multi=hero.copy(data=obj("""{"values":{"lvl":{"level":4},"classes":[{"id":1,"level":1},{"id":2,"level":3}]}}"""))
        val options=listOf(other,parent)
        val choice=plan("""{"advance":true,"classId":2}""",options,multi)
        assertEquals(1,abilitySelectionCount(parent,choice.preview))
        assertEquals(2,abilitySelectionCount(parent,choice.copy(input=obj("""{"advance":true,"classId":1}""")).preview))
        assertEquals(4,multi.values["lvl"].objectValue()["level"].number())
    }

    @Test fun retainedSpellsCountEvenWhenTheirBookIsNotSelectable() {
        val p=plan("""{"advance":true}""")
        val filtered=p.copy(items=p.items-11L-14L,sheetItems=p.items)
        assertTrue(filtered.magic.errors().isEmpty())
        assertEquals(1,filtered.magic.allowance(false))
        assertTrue(filtered.magic.eligibility(filtered.items[15]).isNotEmpty())
        val missing=filtered.copy(sheetItems=emptyMap())
        assertTrue(missing.magic.errors().isNotEmpty())
        assertFailsWith<IllegalArgumentException> { levelAdvancementPatches(missing) }
    }

    @Test fun pactSlotPromotionRetainsSpendingAndDoesNotInventEarlyMagic() {
        val pact=item(1,9,"""{"caster_progression":"pact","spellcasting":{"ability":6}}""")
        val sheet=hero.copy(data=obj("""{"values":{"lvl":{"level":2},"classes":[{"id":1,"level":2}],
            "spells":{"slot_pools":{"short_rest":[{"level":1,"total":2,"used":1}]}}}}"""))
        val p=plan("""{"advance":true}""",listOf(pact),sheet)
        val pools=p.preview.values["spells"].objectValue()["slot_pools"].objectValue()
        assertEquals(obj("""{"level":2,"total":2,"used":1}"""),pools["short_rest"].arrayValue().single())
        val late=item(1,9,"""{"caster_progression":"third","spellcasting":{"start_level":3,"ability":4}}""")
        val early=hero.copy(data=obj("""{"values":{"lvl":{"level":1},"classes":[{"id":1,"level":1}]}}"""))
        val before=plan("""{"advance":true}""",listOf(late),early)
        assertNull(before.magic.rules)
        assertNull(before.preview.values["spells"])
    }
}
