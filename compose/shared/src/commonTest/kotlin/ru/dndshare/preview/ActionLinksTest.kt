package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.preview.catalogue.*

class ActionLinksTest {
    private fun obj(raw: String) = Json.parseToJsonElement(raw).jsonObject
    private val action = obj("""{"title":"Удар","resource_cost":0,"other":17}""")
    private val owner = obj("""{"max_use":0,"use_resources":[{"key":"ki","title":"Энергия"}]}""")

    @Test fun sourcesAreExclusiveAndExternalMainResourcesKeepTheirOwner() {
        val targets = ruleTargets("resource",81,"Монах",owner)
        assertEquals(listOf("","ki"),targets.map { it.key })
        assertEquals(Spend.Self,action.withSpend(Spend.Resource,targets.first(),81).spend())
        val external = action.withSpend(Spend.Resource,targets.first(),82)
        assertEquals(Spend.Resource,external.spend())
        assertEquals(JsonPrimitive(81),external["resource_item_id"])
        assertNull(actionIssue(external, obj("{}")))
        val local = external.withSpend(Spend.Resource,targets.last(),81)
        assertFalse("resource_item_id" in local)
        assertEquals(JsonPrimitive("ki"),local["resource_key"])
        val pool = local.withSpend(Spend.Pool,RuleTarget(7,"Класс","pool","Канал","Ресурс класса"))
        assertEquals(Spend.Pool,pool.spend())
        assertFalse("resource_key" in pool || "resource_item_id" in pool)
        assertEquals(JsonPrimitive(0),pool["resource_cost"])
        assertEquals(obj("""{"title":"Удар","other":17,"uses_resource":false}"""),pool.withSpend(Spend.None))
    }

    @Test fun incompleteAndInvalidActionsCannotBeSaved() {
        assertNull(actionIssue(action.withSpend(Spend.Self),owner))
        assertNotNull(actionIssue(action.withSpend(Spend.Self),obj("{}")))
        for (mode in listOf(Spend.Resource,Spend.Pool)) assertNotNull(actionIssue(action.withSpend(mode),owner))
        assertNotNull(actionIssue(obj("""{"title":"Опора","target_kind":"weapon"}"""),owner))
        assertNotNull(actionIssue(obj("""{"title":"Ритуал","action_type":"timed","time":{"kind":"minutes","value":0}}"""),owner))
        val weapon = obj("""{"title":"Опора","target_kind":"weapon","status_effect_code":"mark","target_parameter":"weapon"}""")
        assertNull(actionIssue(weapon,owner))
        assertEquals(obj("""{"title":"Опора"}"""),changedField(weapon,3,"feature_actions.target_kind",null))
        assertEquals("mark",ruleTargets("status",5,"Метка",obj("""{"code":"mark"}""")).single().key)
    }

    @Test fun renameFollowsLocalLinksOnlyAndNeverGuessesOnCollision() {
        val data = obj("""{"use_resources":[{"key":"ki"},{"key":"other"}],
            "feature_actions":[{"resource_key":"ki"},{"resource_item_id":14,"resource_key":"ki"}]}""")
        val changed = JsonObject(data + ("use_resources" to obj("""{"rows":[{"key":"focus"},{"key":"other"}]}""").getValue("rows")))
        val result = followRuleRename(data,changed,"use_resources",13)
        val links = result.getValue("feature_actions").jsonArray
        assertEquals(JsonPrimitive("focus"),links[0].jsonObject["resource_key"])
        assertEquals(JsonPrimitive("ki"),links[1].jsonObject["resource_key"])
        val conflict = obj(changed.toString().replace("focus","other"))
        assertEquals(conflict,followRuleRename(data,conflict,"use_resources",13))
    }

    @Test fun damageRenamesUpdateWidgetsEffectsAndDependentDamage() {
        val data = obj("""{"weapon_damage":[{"key":"fire"},{"key":"ice","requires_damage_key":"fire"}],
          "sheet_widgets":[{"value_source":"weapon_damage","weapon_damage_key":"fire"}],
          "status_effects":[{"weapon_damage_key":"fire"}]}""")
        val next = obj(data.toString().replaceFirst("fire","flame"))
        assertEquals(obj(data.toString().replace("fire","flame")),followRuleRename(data,next,"weapon_damage",13))
    }

    @Test fun menuCountersUseBothContainerAndField() {
        val data = obj("""{"feature_actions":[{"menu_effects":[{"kind":"adjust_counter","value_id":"fatigue",
          "counter_key":"level","title":"Усталость"}]}]}""")
        val counter = ruleTargets("counter",8,"Состояния",data).single()
        assertEquals("fatigue",counter.valueId)
        assertEquals("level",counter.key)
    }

    @Test fun changingTheLinkedEffectClearsOnlyItsParameters() {
        val link = obj("""{"effect":{"id":81},"key":"mark","parameter_bindings":[{"key":"ac","value":2}]}""")
        assertTrue("parameter_bindings" in changedField(link,3,"status_effects.effect",JsonPrimitive(81)))
        val next = changedField(link,3,"status_effects.effect",obj("""{"id":82}"""))
        assertEquals(obj("""{"effect":{"id":82},"key":"mark"}"""),next)
        val data = obj("""{"rules":[{"kind":"armor_bonus","value_parameter":"ac"},
            {"damage":[{"dice_count_parameter":"count","label":"Пламя"}]}]}""")
        val params = effectParameters(data,listOf(obj("""{"key":"external"}""")))
        assertEquals(mapOf("ac" to "Бонус к КД","count" to "Число костей · Пламя","external" to "external"),params)
        val fixed = bindingSource(obj("""{"minimum":2,"step":1,"extra":42}"""),"ac","fixed")
        assertEquals(obj("""{"value":0,"source":"fixed","key":"ac","extra":42}"""),fixed)
        assertEquals(obj("""{"source":"scaling_value","key":"ac","extra":42}"""),bindingSource(fixed,"ac","scaling_value"))
    }
}
