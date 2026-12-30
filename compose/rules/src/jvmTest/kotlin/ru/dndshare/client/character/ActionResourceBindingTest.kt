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
