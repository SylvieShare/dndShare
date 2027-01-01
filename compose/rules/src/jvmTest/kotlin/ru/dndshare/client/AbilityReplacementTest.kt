package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class AbilityReplacementTest {
    private fun obj(s: String) = WireJson.parseToJsonElement(s).jsonObject
    private fun feature(id: Long, data: String) = CatalogueItem(id,4,"Вариант $id",data=obj(data))
    private val job = CatalogueItem(1,9,"Класс",data=obj("""{"hit_die":"d8"}"""))
    private val parent = feature(10,"""{"class_ids":[1],"ability_selection":{
        "counts":[{"level":1,"count":1}],"replace_count":1,"replace_levels":[3]}}""")
    private val previous = feature(11,"""{"selection_parent_id":10,"max_use":4,"choices":[
        {"key":"spell","text":"Заклинание","from_item_type_id":5,"grant_spells":true}]}""")
    private val replacement = feature(12,"""{"selection_parent_id":10,"max_use":2,
        "granted_spells":[{"spell":23,"ability":5}]}""")
    private val items = listOf(job,parent,previous,replacement,CatalogueItem(21,5,"А"),CatalogueItem(22,5,"Б"),
        CatalogueItem(23,5,"В")).associateBy { it.id }
    private val hero = CharacterSheet("DND5",1,obj("""{"values":{
        "lvl":{"level":2},"classes":[{"id":1,"level":2}],"hp":{"current":9,"max":{"base":12}},
        "abilities_class":[{"id":10},{"id":11,"selection_source":10,"uid":"old","count":1,
            "resource_version":1,"choices":{"spell":[21]}}],
        "feature_choices":{"11":[21],"11:removed":[4],"111":[88]},
        "states":[{"source":{"kind":"ability","item_id":11,"entry_key":"old"}},
            {"source":{"kind":"feature_action","item_id":11}},
            {"source":{"kind":"spell","item_id":11}},
            {"source":{"kind":"ability","item_id":11,"entry_key":"other"}},
            {"source":{"kind":"ability","item_id":11,"value_id":"abilities_story"}}],
        "spells":{"tabs":[],"grants":[{"id":21,"key":"manual","source":{"kind":"manual"}},
            {"id":21,"key":"ability:11:spell:21","source":{"kind":"ability","item_id":11}}]}
    }}"""),1)
    private fun plan(raw: String) = LevelAdvancement(hero,obj(raw),items,testPolicy(hero,items))
    private fun commit(p: LevelAdvancement) = p.sheet.copy(data=applySheetPatches(p.sheet.data,levelAdvancementPatches(p)))
    private fun grants(s: CharacterSheet) = s.values["spells"].objectValue()["grants"].arrayValue().map { it.referenceId() }

    @Test fun changingOnlyNestedAnswersPreservesUidAndSpentCharges() {
        val p = plan("""{"advance":true,"choices":{"11":{"spell":[22]}}}""")
        for (next in listOf(p.preview,commit(p))) {
            val retained = next.values["abilities_class"].arrayValue().last().jsonObject
            assertEquals("old",retained.text("uid"))
            assertEquals(1,retained["count"].number())
            assertEquals(obj("""{"spell":[22]}"""),retained["choices"])
            assertEquals(obj("""{"11":[22],"111":[88]}"""),next.values["feature_choices"])
            assertEquals(listOf(21L,22L),grants(next))
            assertEquals(hero.values["states"],next.values["states"])
        }
    }

    @Test fun replacementPrunesOnlyOwnedEffectsAndKeepsTheManualSpell() {
        val p = plan("""{"advance":true,"selections":{"10":[12]}}""")
        for (next in listOf(p.preview,commit(p))) {
            assertEquals(hero.values["states"].arrayValue().drop(2),next.values["states"].arrayValue())
            assertEquals(obj("""{"111":[88]}"""),next.values["feature_choices"])
            assertEquals(listOf(21L,23L),grants(next))
            val added = next.values["abilities_class"].arrayValue().last().jsonObject
            assertEquals(2,added["count"].number())
            assertEquals(10L,added["selection_source"].referenceId())
        }
    }

    @Test fun replacingAnImportedChildDeletesOnlyItsOwnOldEffects() {
        val imported=hero.copy(data=obj("""{"values":{"lvl":{"level":2},"classes":[{"id":1,"level":2}],
            "abilities_class":[{"id":10},{"id":11,"uid":"old"}],
            "states":[{"uid":"legacy","source":{"kind":"ability","item_id":11}},
              {"uid":"other","source":{"kind":"spell","item_id":11}}]}}"""))
        val p=plan("""{"advance":true,"selections":{"10":[12]}}""").copy(sheet=imported)
        for(next in listOf(p.preview,commit(p))) {
            assertEquals(listOf(10L,12L),next.values["abilities_class"].arrayValue().map { it.referenceId() })
            assertEquals("other",next.values["states"].arrayValue().single().objectValue().text("uid"))
        }
        assertEquals(2,imported.values["states"].arrayValue().size)
    }

    @Test fun excludedOriginalRemainsAvailableForCancellingAChangeButNoOtherExcludedOptionDoes() {
        val p = plan("""{"advance":true,"selections":{"10":[12]}}""").copy(items=items-11L,sheetItems=items)
        val menu = p.selectionMenu(parent,p.preview)
        assertTrue(menu.options.any { it.id==11L })
        assertFalse("11" in menu.unavailable)
        val restored = p.copy(input=obj("""{"advance":true,"selections":{"10":[11]}}"""))
        assertEquals(hero.values["abilities_class"],commit(restored).values["abilities_class"])
        assertFailsWith<IllegalArgumentException> { commit(p.copy(items=items-12L)) }
    }

    @Test fun excludedSpellsAreRetainedButCannotBeGrantedFromAStaleChoice() {
        val settings = obj("""{"contentSources":{"mode":"selected","ids":[3]}}""")
        val limited = hero.copy(data=JsonObject(hero.data + ("settings" to settings)))
        val references = items.mapValues { (_,item) ->
            if (item.typeId == 5L) item.copy(contentSources=listOf(Book(7,"Старая книга"))) else item
        }
        val p = plan("""{"advance":true}""").copy(sheet=limited,items=items-21L-22L,sheetItems=references)
        assertEquals(hero.values["abilities_class"],commit(p).values["abilities_class"])
        assertFailsWith<IllegalArgumentException> {
            commit(p.copy(input=obj("""{"advance":true,"choices":{"11":{"spell":[22]}}}""")))
        }
    }

    @Test fun blockedReplacementCannotBeForcedByRestoringADraft() {
        val locked = parent.copy(data=obj("""{"class_ids":[1],"ability_selection":{
            "counts":[{"level":1,"count":1}],"replace_count":1,"replace_levels":[4]}}"""))
        val p = plan("""{"advance":true}""").copy(items=items+(10L to locked))
        val menu = p.selectionMenu(locked,p.preview)
        assertEquals(0,menu.remainingReplacements)
        assertTrue("11" in menu.unavailable && "12" in menu.unavailable)
        assertFailsWith<IllegalArgumentException> { commit(p.copy(input=obj("""{"selections":{"10":[12]}}"""))) }
    }
}
