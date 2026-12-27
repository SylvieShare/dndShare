package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.preview.catalogue.*
import ru.dndshare.client.model.*
import ru.dndshare.client.character.*

class ProgressionEditorTest {
    private fun obj(raw:String)=Json.parseToJsonElement(raw).jsonObject

    @Test fun stepsRespectAcquisitionAndPreserveUnrelatedFields() {
        val data=obj("""{"level":3,"scaling":[{"level":3,"value":"+2","uses":2,"note":"A","extension":7},{"level":20,"uses":0}],
            "display_scaling":[{"level":4,"label":"Удар"}]}""")
        assertEquals(4,nextStep(data,"scaling"))
        assertEquals(5,nextStep(data,"display_scaling"))
        assertEquals("+2",abilityScalingLabel(data,3))
        assertEquals("Удар",abilityScalingLabel(data,5))
        val cleaned=withoutUses(data)
        assertEquals(obj("""{"level":3,"value":"+2","note":"A","extension":7}"""),cleaned["scaling"]!!.jsonArray.first())
        assertEquals(data["display_scaling"],cleaned["display_scaling"])
        assertNull(nextStep(obj("""{"level":20,"scaling":[{"level":20}]}"""),"scaling"))
    }

    @Test fun invalidProgressionDoesNotReachTheServer() {
        fun issue(key:String,rows:String)=repeatedIssue(key,emptyList(),Json.parseToJsonElement(rows).jsonArray)
        for (key in listOf("scaling","display_scaling")) {
            assertNotNull(issue(key,"""[{"level":2},{"level":2}]"""))
            assertNotNull(issue(key,"""[{"level":21}]"""))
            assertNotNull(issue(key,"""[{}]"""))
            assertNull(issue(key,"""[{"level":1},{"level":20}]"""))
        }
        assertNotNull(issue("scaling","""[{"level":1,"uses":-1}]"""))
        assertNull(issue("scaling","""[{"level":1,"uses":0}]"""))
    }

    @Test fun explicitClassNeverDefaultsToTotalLevel() {
        assertNotNull(catalogueProfileIssue(4,obj("""{"level_source":"class"}""")))
        val bound=obj("""{"class_ids":[{"id":42}]}""")
        val specific=changedField(bound,4,"level_source",JsonPrimitive("class"))
        assertEquals(JsonPrimitive(42),specific["level_class_id"])
        assertNull(catalogueProfileIssue(4,specific))
        assertFalse("level_class_id" in changedField(specific,4,"level_source",JsonPrimitive("character")))
    }

    @Test fun effectKindsKeepExtensionsAndDiscardIncompatibleRestrictions() {
        val old=obj("""{"kind":"roll_mode","mode":"advantage","scopes":["attack"],"requires_armor":true,"extension":7}""")
        val blocked=changedField(old,15,"derived_effects.kind",JsonPrimitive("activity_block"))
        assertEquals(obj("""{"kind":"activity_block","extension":7}"""),blocked)
        assertTrue(derivedVisible("scopes",blocked,blocked,15))
        assertFalse(derivedVisible("mode",blocked,blocked,15))
        val naked=changedField(old,3,"derived_effects.requires_no_armor",JsonPrimitive(true))
        assertFalse("requires_armor" in naked)
        val bonus=obj("""{"kind":"speed_bonus","value_parameter":"speed"}""")
        assertFalse(derivedVisible("value",bonus,bonus,15))
        assertTrue(derivedVisible("value",bonus,bonus,3))
        assertFalse(derivedVisible("value_parameter",bonus,bonus,3))
    }

    @Test fun unionAnswersRetainPrefixAndChoiceChangesDropStaleFilters() {
        val root=obj("""{"choices":[{"key":"a","source":"suggest_union","suggest_sources":[
            {"suggest_id":15,"prefix":"s","label":"Навык"},{"suggest_id":5,"prefix":"t","label":"Инструмент"}]}]}""")
        val row=obj("""{"kind":"skill_bonus","choice_key":"a","target_from_choice":true,"choice_value_prefix":"s","choice_values":["s:2"]}""")
        val options=choiceOptions(row.boundChoice(root)!!,mapOf("15" to listOf(Suggest(2,15,"Атлетика")),"5" to listOf(Suggest(2,5,"Лира"))))
        assertEquals(listOf("s:2" to "Атлетика · Навык","t:2" to "Лира · Инструмент"),options)
        assertFalse(derivedVisible("skill_ids",row,root,3))
        assertTrue(derivedVisible("choice_value_prefix",row,root,3))
        assertEquals(obj("""{"kind":"skill_bonus"}"""),changedField(row,3,"derived_effects.choice_key",null))
    }
}
