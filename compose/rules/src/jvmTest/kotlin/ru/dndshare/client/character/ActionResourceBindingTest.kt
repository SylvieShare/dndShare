package ru.dndshare.client.character

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.*

class ActionResourceBindingTest {
    private fun obj(raw:String)=Json.parseToJsonElement(raw).jsonObject
    private fun sheet(fields:String)=CharacterSheet("DND5",1,obj("""{"values":{"lvl":{"level":5},$fields}}"""),1)
    private val two=sheet(""""items":{"equipped":[
        {"uid":"a","item_id":12,"params":{"magic":{"resource_counts":{"moon":4}}}},
        {"uid":"b","item_id":12,"params":{"magic":{"resource_counts":{"moon":2}}}}]}""")
    private val charm=CatalogueItem(12,19,"Знак",data=obj("""{"attunement":"none",
        "use_resources":[{"key":"moon","max_use":4,"title":"Лунный свет"}],
        "feature_actions":[{"title":"Свет","resource_item_id":12,"resource_key":"moon","resource_cost":2}]}"""))
    private val ref=obj("""{"id":91,"slotless":true,"source":{"kind":"magic_item","item_id":12,"entry_key":"b"}}""")

    @Test fun explicitChargeUsesOnlyTheGrantingInstanceAndOneEvent() {
        val items=mapOf(12L to charm)
        val pools=resourceControls(two,items)
        val actions=featureActions(two,items,pools)
        val second=actions.single { it.feature?.entry?.text("uid")=="b" }
        val charge=assertNotNull(spellCharge(ref,"Свет",second,pools))
        assertEquals(2,charge.cost)
        assertTrue(charge.available)
        assertEquals("b",charge.resource.owner?.entryKey)
        assertNull(spellCharge(ref,"Свет",actions.first(),pools))
        val next=charge.resource.value-charge.cost
        val changes=resourceChangePatches(two,charge.resource,next,items)
        val saved=two.copy(data=applySheetPatches(two.data,changes))
        assertEquals(listOf(4,0),resourceControls(saved,items).map { it.value })
        val event=assertNotNull(charge.resource.changeEvent(next,items))
        assertEquals("b",event.data.text("instanceUid"))
        assertEquals(-2,event.data["resourceChanges"].arrayValue().single().objectValue()["delta"].number())
        val after=featureActions(saved,items).last()
        assertFalse(assertNotNull(spellCharge(ref,"Свет",after,resourceControls(saved,items))).available)
    }

    @Test fun defaultCostNeverBlocksAFreeWeaponEffect() {
        val source=CatalogueItem(1,4,"Печать",data=obj("""{"feature_actions":[
            {"key":"light","title":"Свет","resource_cost":1,"resource_item_id":null,
             "target_kind":"weapon","status_effect_code":"light"}]}"""))
        val effect=CatalogueItem(2,15,"Свет",data=obj("""{"code":"light"}"""))
        val items=mapOf(1L to source,2L to effect)
        val hero=sheet(""""abilities_class":[{"id":1}],"weapon":[{"uid":"sword","item_id":3}],"states":[]""")
        val action=featureActions(hero,items).single()
        assertEquals(0,action.resourceCost)
        assertNull(action.resource)
        val target=hero.values["weapon"].arrayValue().single().objectValue()
        assertEquals(0,action.targetEvent(target,items).data["cost"].number(-1))
        val changes=featureActionPatches(hero,action.key,obj("""{"operation":"target","targetUid":"sword"}"""),items)
        assertEquals(sheetPath("values","states"),changes.single().path)
    }

    @Test fun manualTimedActionKeepsRichDescriptionAndImportedConditions() {
        val hero=sheet(""""actions":[{"uid":"manual","title":"Ритуал","action_type":"timed",
            "time":{"value":10,"unit":"minute"},"requirements":[{"label":"Огонь"}],"description":"<b>Огонь</b>"}]""")
        val original=featureActions(hero,emptyMap()).single()
        val patch=hero.manualActionPatch(original,obj("""{"title":"Новый ритуал","description":"<i>Искра</i>"}"""))
        val next=hero.copy(data=applySheetPatches(hero.data,listOf(patch)))
        val saved=featureActions(next,emptyMap()).single()
        assertEquals(original.key,saved.key)
        assertEquals("<i>Искра</i>",saved.description)
        assertEquals(original.definition["requirements"],saved.definition["requirements"])
        assertEquals(original.definition["time"],saved.definition["time"])
        assertFailsWith<IllegalArgumentException> { next.manualActionPatch(original,obj("""{"title":"Старая правка"}""")) }

        val converted=next.manualActionPatch(saved,obj("""{"action_type":"action"}"""))
        val action=featureActions(next.copy(data=applySheetPatches(next.data,listOf(converted))),emptyMap()).single()
        assertEquals("action",action.type)
        assertNull(action.definition["time"])
    }

    @Test fun toggleSpendsOnActivationAndAddsTheEndEffectOnlyOnce() {
        val hero=sheet(""""abilities_class":[{"id":10,"uid":"rage","count":2}],
            "states":[{"uid":"focus","effect_id":200,"concentration":true}]""")
        val ability=CatalogueItem(10,4,"Ярость",data=obj("""{"max_use":3,"scaling":[{"level":1,"value":"+2"}],
            "status_effects":[{"key":"rage","effect":100,"parameter_bindings":[{"key":"bonus","source":"scaling_value"}]}],
            "sheet_widgets":[{"key":"rage","kind":"toggle","status_effect_key":"rage"}]}"""))
        val state=CatalogueItem(100,15,"Ярость",data=obj("""{"on_end_effect":101,
            "derived_effects":[{"kind":"activity_block","scopes":["concentration"]}]}"""))
        val items=listOf(ability,state,CatalogueItem(101,15,"Усталость"),CatalogueItem(200,15,"Концентрация"))
            .associateBy { it.id }
        val key=featureWidgets(hero,items).single().key
        val active=hero.copy(data=applySheetPatches(hero.data,featureWidgetPatches(hero,key,items)))
        assertEquals(1,resourceControls(active,items).single().value)
        val activeEffect=active.values["states"].arrayValue().single().objectValue()
        assertEquals(100L,activeEffect["effect_id"].referenceId())
        assertEquals(2,activeEffect["params"].objectValue()["bonus"].number())
        val inactive=active.copy(data=applySheetPatches(active.data,featureWidgetPatches(active,key,items)))
        assertEquals(1,resourceControls(inactive,items).single().value)
        assertEquals(101L,inactive.values["states"].arrayValue().single().objectValue()["effect_id"].referenceId())
    }

    @Test fun targetActionAndCounterKeepTheSpentChargeAndEnforceTheirBounds() {
        val hero=sheet(""""abilities_class":[{"id":20,"count":2}],"weapon":[{"uid":"blade","item_id":1}],
            "exhaustion":{"level":5},"states":[]""")
        val ability=CatalogueItem(20,4,"Огонь",data=obj("""{"max_use":3,"feature_actions":[{"key":"fire",
            "title":"Пламя","action_type":"bonus_action","uses_resource":true,"resource_cost":1,"target_kind":"weapon",
            "status_effect_code":"flame","menu_effects":[{"key":"tired","kind":"adjust_counter",
                "value_id":"exhaustion","counter_key":"level","delta":1,"max":6}]}]}"""))
        val effect=CatalogueItem(100,15,"Пылающий клинок",data=obj("""{"code":"flame"}"""))
        val items=listOf(ability,effect,CatalogueItem(1,1,"Клинок")).associateBy { it.id }
        val key=featureActions(hero,items).single().key
        val input=obj("""{"operation":"target","targetUid":"blade"}""")
        val active=hero.copy(data=applySheetPatches(hero.data,featureActionPatches(hero,key,input,items)))
        assertEquals(1,resourceControls(active,items).single().value)
        assertEquals("blade",active.values["states"].arrayValue().single().objectValue()["params"].objectValue().text("weapon_uid"))
        assertFailsWith<IllegalArgumentException> { featureActionPatches(active,key,input,items) }

        val counter=obj("""{"operation":"effect","effectKey":"tired"}""")
        val exhausted=active.copy(data=applySheetPatches(active.data,featureActionPatches(active,key,counter,items)))
        assertEquals(6,exhausted.values["exhaustion"].objectValue()["level"].number())
        assertEquals(1,resourceControls(exhausted,items).single().value)
        assertFailsWith<IllegalArgumentException> { featureActionPatches(exhausted,key,counter,items) }
    }

    @Test fun noGuessingWhenAnotherItemHasMultipleMatchingCounters() {
        val source=OwnedFeature(CatalogueItem(2,4,"Дар"),obj("""{"id":2}"""),"abilities_class")
        val link=ActionResourceBinding(obj("""{"resource_item_id":12,"resource_key":"moon","resource_cost":1}"""))
        val pools=resourceControls(two,mapOf(12L to charm))
        assertNull(link.resolve(source,pools))
        assertEquals(pools.last(),link.resolve(source,pools.takeLast(1)))
        val local=ActionResourceBinding(obj("""{"uses_resource":true,"resource_item_id":null,"resource_key":"moon"}"""))
        assertEquals(pools.last(),local.resolve(ownedFeatures(two,mapOf(12L to charm)).last(),pools))
        val free=FeatureAction("key","Свет","action","",obj("""{"uses_resource":true,"resource_cost":0}"""),
            ownedFeatures(two,mapOf(12L to charm)).last(),pools.last())
        assertNull(spellCharge(ref,"Лунный свет",free,pools))
        assertNull(spellCharge(ref,"Лунный свет",free.copy(resource=null),pools))
    }
}
