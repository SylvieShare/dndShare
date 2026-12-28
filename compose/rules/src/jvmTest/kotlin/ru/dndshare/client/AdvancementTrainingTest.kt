package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class AdvancementTrainingTest {
    private fun obj(raw: String) = WireJson.parseToJsonElement(raw).jsonObject
    private fun row(id: Long, type: Long, data: String, key: String = "") =
        CatalogueItem(id,type,"Запись $id",key,data=obj(data))
    private val job = row(10,9,"""{"hit_die":"d8","asi_levels":"4,8","subclass_level":3}""")
    private val bard = row(11,9,"""{"hit_die":"d8","skill_choice":{"from":[1,2]},
        "tool_prof_choice":{"from":[300,301]}}""","Bard")
    private val meta = HandbookMetadata(suggests=mapOf(
        "5" to listOf(Suggest(300,5,"Флейта"),Suggest(301,5,"Лира"),Suggest(310,5,"Инструменты кузнеца")),
        "15" to listOf(Suggest(1,15,"Первый"),Suggest(2,15,"Второй"),Suggest(3,15,"Третий"))))
    private val hero = CharacterSheet("DND5",1,obj("""{"values":{
        "lvl":{"level":3},"classes":[{"id":10,"level":3}],
        "CHA":{"value":{"base":15}},"CON":{"value":{"base":12}},
        "proficiencies":{"Инструменты":["Флейта"]},
        "abilities_class":[{"id":44,"count":0,"resource_version":1}],
        "hp":{"current":18,"max":{"base":19}}}}"""),1)
    private val owned = row(44,4,"""{"max_use":4,"derived_effects":[{"kind":"skill_proficiency",
        "target_ids":[1],"rank":1}]}""")
    private fun plan(raw: String,vararg added: CatalogueItem): LevelAdvancement {
        val items = (listOf(job,owned,bard)+added).associateBy { it.id }
        return LevelAdvancement(hero,obj(raw),items,testPolicy(hero,items),meta)
    }
    private fun commit(p: LevelAdvancement) = p.sheet.copy(data=applySheetPatches(p.sheet.data,levelAdvancementPatches(p)))

    @Test fun bardUsesOnlyClassInstrumentsAndCountsDerivedSkills() {
        val p = plan("""{"advance":true,"classId":11,"multiclassSkill":2,"multiclassTool":301}""")
        val skill = p.training.single { it.field=="multiclassSkill" }
        val tool = p.training.single { it.field=="multiclassTool" }
        assertEquals(listOf(300L,301L),tool.options.map { it.id })
        assertEquals(setOf(300L),tool.owned)
        assertEquals(setOf(1L),skill.owned)
        val saved = commit(p)
        for (sheet in listOf(p.preview,saved)) {
            assertEquals(1,characterChoiceRank("skill:2",sheet,p.items,meta))
            assertEquals(1,characterChoiceRank("tool:301",sheet,p.items,meta))
        }
        for ((key,id) in listOf("multiclassTool" to 310,"multiclassTool" to 300,
            "multiclassSkill" to 3,"multiclassSkill" to 1)) {
            assertFailsWith<IllegalArgumentException> { commit(p.copy(input=JsonObject(p.input+(key to JsonPrimitive(id))))) }
        }
        assertTrue(p.copy(sheet=saved).training.isEmpty())
    }

    @Test fun partialDictionariesAndStaleSelectionsMustNotSilentlyGrantOrDropAnything() {
        val p = plan("""{"advance":true,"classId":11,"multiclassSkill":2,"multiclassTool":300}""")
        val partial = p.copy(metadata = meta.copy(suggests = meta.suggests + ("5" to listOf(Suggest(300,5,"Флейта")))))
        assertFalse(partial.training.last().exhausted)
        assertFailsWith<IllegalArgumentException> { commit(partial) }
        val parent = row(72,4,"""{"level":4,"class_ids":[10],"ability_selection":{"counts":[{"level":4,"count":1}]}}""")
        val child = row(73,4,"""{"selection_parent_id":72,"level":4,"max_use_level_multiplier":2}""")
        val valid = plan("""{"advance":true,"classId":10,"asiMode":"skip","selections":{"72":[73]}}""",parent,child)
        for (next in listOf(valid.preview,commit(valid))) {
            val childEntry = next.values["abilities_class"].arrayValue().single { it.referenceId()==73L }.jsonObject
            assertEquals(8,childEntry["count"].number())
        }
        for (bad in listOf("""{"72":[73,999]}""","""{"72":[73],"80":[]}""")) {
            assertFailsWith<IllegalArgumentException> { commit(valid.copy(input = JsonObject(valid.input + ("selections" to obj(bad))))) }
        }
    }

    @Test fun newCountersUseFinalStatAndLevelWithoutRefreshingExistingUses() {
        val feature = row(42,4,"""{"class_ids":[10],"level":4,"max_use_stat":6}""")
        val feat = row(43,7,"""{"asi":[{"ability":6,"bonus":1}],"max_use_level_multiplier":2}""")
        val p = plan("""{"advance":true,"classId":10,"asiMode":"feat","featId":43}""",feature,feat)
        for (sheet in listOf(p.preview,commit(p))) {
            assertEquals(16,sheet.statScore("CHA"))
            val abilities = sheet.values["abilities_class"].arrayValue().associate { it.referenceId() to it.jsonObject["count"].number() }
            assertEquals(0,abilities[44L])
            assertEquals(3,abilities[42L])
            assertEquals(8,sheet.values["abilities_feats"].arrayValue().single().jsonObject["count"].number())
        }
        val stat = plan("""{"advance":true,"classId":10,"asiMode":"stats","asi":{"CHA":1,"CON":1}}""",feature)
        assertEquals(3,commit(stat).values["abilities_class"].arrayValue().last().jsonObject["count"].number())
    }

    @Test fun earlyUnrelatedAndUnavailableSubclassesCannotOverwriteTheSheet() {
        val one = row(71,17,"""{"class":10}""")
        val two = row(72,17,"""{"class":10}""")
        val other = row(73,17,"""{"class":11}""")
        val p = plan("""{"advance":true,"classId":10,"subclassId":71,"asiMode":"skip"}""",one,two,other)
        val advanced = commit(p)
        val wrong = JsonObject(p.input+("subclassId" to JsonPrimitive(72)))
        assertFailsWith<IllegalArgumentException> { commit(p.copy(sheet=advanced,input=wrong)) }
        for (invalid in listOf(73,999)) assertFailsWith<IllegalArgumentException> {
            commit(p.copy(input=JsonObject(p.input+("subclassId" to JsonPrimitive(invalid)))))
        }
        assertFailsWith<IllegalArgumentException> {
            commit(p.copy(input=obj("""{"classId":11,"subclassId":73,"multiclassSkill":2,"multiclassTool":301}""")))
        }
    }
}
