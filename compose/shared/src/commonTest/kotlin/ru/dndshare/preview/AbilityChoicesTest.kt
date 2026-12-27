package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.catalogue.*

class AbilityChoicesTest {
    private fun obj(s:String) = Json.parseToJsonElement(s).jsonObject
    private val data = obj("""{"race_ids":[{"id":1}],"choices":[
        {"key":"school","source":"inline","text":"Школа","options":[
          {"label":"Маг","value":"42","casting_ability":4},{"label":"Жрец","value":"43","casting_ability":5}]},
        {"key":"spell","source":"item","from_item_type_id":5,"depends_on_choice":"school",
         "item_filter":{"lvl":1},"item_filter_from_choice":{"path":"classes.id","choice_key":"school"},
         "grant_spells":true,"casting_ability_choice_key":"school","slotless":true,"cast_level":2}],
         "granted_spells":[{"spell":104,"ability":6,"level":3}]}""")
    private val items = listOf(CatalogueItem(1,8,"Раса"),CatalogueItem(10,3,"Дар",data=data),
        CatalogueItem(101,5,"Щит",data=obj("""{"classes":[{"id":42}],"lvl":1}""")),
        CatalogueItem(102,5,"Свет",data=obj("""{"classes":[{"id":42}],"lvl":0}""")),
        CatalogueItem(103,5,"Слово",data=obj("""{"classes":[{"id":43}],"lvl":1}""")),
        CatalogueItem(104,5,"Знак"))

    @Test fun wizardFiltersByPreviousAnswerAndLevel() {
        assertNull(choiceIssue(data))
        fun spells(answer:List<String>):CreationChoice {
            val draft=CreationDraft(selected=mapOf("race" to 1L),choices=mapOf("10|school" to answer))
            return creationChoices(CreationContext(draft,items,HandbookMetadata(),obj("{}")),1).single { it.key=="10|spell" }
        }
        assertTrue(spells(emptyList()).waitingForChoice)
        assertTrue(spells(emptyList()).options.isEmpty())
        assertEquals(listOf("101" to "Щит"),spells(listOf("42")).options)
        assertEquals(listOf("103" to "Слово"),spells(listOf("43")).options)
    }

    @Test fun grantsUseSelectedStatAndRespectAcquisitionLevel() {
        fun grants(level:Int):List<JsonObject> {
            val sheet=CharacterSheet("DND5",1,obj("""{"values":{"lvl":{"level":$level},
                "abilities_race":[{"id":10,"choices":{"school":["42"],"spell":["101"]}}]}}"""),1)
            return syncAbilitySpellGrants(sheet,items.associateBy { it.id },emptyList()).map { it.jsonObject }
        }
        val single=grants(1).single()
        assertEquals("101",single.text("id"))
        assertEquals("4",single.text("casting_ability"))
        assertEquals("2",single.text("cast_level"))
        assertEquals("true",single.text("slotless"))
        assertEquals(setOf("101","104"),grants(3).map { it.text("id") }.toSet())
    }

    @Test fun prerequisitesCheckAnyStatMagicArmorAndLevel() {
        val feat=CatalogueItem(9,7,"Черта",data=obj("""{"prereq":{"min_stats_mode":"any","min_level":4,
            "spellcasting":true,"armor_prof":[2],"min_stats":[{"ability":1,"value":13},{"ability":2,"value":13}]}}"""))
        assertNull(choiceIssue(feat.data))
        assertTrue(featRequirements(feat,mapOf("DEX" to 13),4,true,setOf(2L)).isEmpty())
        assertEquals(4,featRequirements(feat,emptyMap(),1,false,emptySet()).size)
    }

    @Test fun dictionaryPrefixesAndNestedPathsMatchTheWizard() {
        assertEquals("skill",dictionarySource(15,"Навыки").text("prefix"))
        assertEquals("dictionary_57",dictionarySource(57,"Прочее").text("prefix"))
        val fields = listOf(obj("""{"key":"classes","name":"Классы","type":"object_array",
          "fields":[{"key":"id","name":"Класс","type":"item"}]}"""))
        assertEquals("Классы · Класс",choicePaths(fields).getValue("classes.id").text("name"))
        val original=obj("""{"choices":[{"key":"a"}],"choice_defenses":[{"choice_key":"a","source_item_id":37}]}""")
        val edited=obj(original.toString().replaceFirst("\"a\"","\"b\""))
        assertEquals(edited,followRuleRename(original,edited,"choices",10))
    }

    @Test fun renameRewritesLinksAndChangingSourceRemovesObsoleteSettings() {
        val renamed=followRuleRename(data,obj(data.toString().replaceFirst("school","class")), "choices",10)
        val spell=renamed.objectRows("choices").last()
        assertEquals(setOf("class"),choiceDependencies(spell))
        assertEquals("class",spell.text("casting_ability_choice_key"))
        assertNull(choiceIssue(renamed))
        val inline=changedField(spell,7,"choices.source",JsonPrimitive("inline"))
        assertEquals(setOf("key","source","depends_on_choice"),inline.keys)
        assertNotNull(choiceIssue(obj(data.toString().replaceFirst("school","spell"))))
        assertNotNull(choiceIssue(obj(data.toString().replaceFirst("school","class"))))
        assertNotNull(choiceIssue(obj("""{"choices":[{"key":"a","source":"suggest","from_suggest_id":5,"depends_on_choice":"b"},
            {"key":"b","source":"suggest","from_suggest_id":6,"depends_on_choice":"a"}]}""")))
    }
}
