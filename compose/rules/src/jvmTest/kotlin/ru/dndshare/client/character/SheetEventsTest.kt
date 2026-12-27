package ru.dndshare.client.character

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

class SheetEventsTest {
    private val item=CatalogueItem(15,19,"Клинок")
    private val items=mapOf(item.id to item)
    private val owner=ResourceOwner(item.id,"magic_items","blade","light")
    private val resource=ResourceControl("pool","Свет",3,5,buildJsonObject { put("color_point","#ffffff") },
        emptyList(),1,owner)

    @Test fun chargeAndConfirmedUseHaveOneDeltaWithTheRightOwner() {
        assertNull(resource.changeEvent(3,items))
        val spent=assertNotNull(resource.changeEvent(2,items))
        assertEquals("resource_used",spent.type)
        assertEquals("Расход ресурса",spent.action)
        assertEquals("Клинок",spent.data["source"].objectValue().text("name"))
        val increase=assertNotNull(resource.changeEvent(9,items))
        assertEquals(5,increase.data["remaining"].number())
        assertEquals(2,increase.data["resourceChanges"].arrayValue().single().jsonObject["delta"].number())
        val rule=buildJsonObject { put("resource_cost",2);put("confirm_label","Ослепить") }
        val use=ConfirmedItemUse(item,"blade",rule,resource,0,"")
        val event=assertNotNull(resource.changeEvent(1,items,use))
        assertEquals("feature_state",event.type)
        assertEquals("Клинок: Ослепить",event.action)
        assertEquals("blade",event.data.text("instanceUid"))
        assertEquals(2,event.data["resourceSpent"].number())
        assertEquals(-2,event.data["resourceChanges"].arrayValue().single().jsonObject["delta"].number())
    }

    @Test fun toggleOnlyChargesOnActivation() {
        val widget=FeatureWidget("x","x",OwnedFeature(item,buildJsonObject {},"magic_items"),
            buildJsonObject { put("active_label","Горит") },"",false,resource,false,null)
        assertEquals("Клинок: Горит",widget.toggleEvent(items).action)
        assertEquals(2,widget.toggleEvent(items).data["remaining"].number())
        assertNull(widget.copy(active=true).toggleEvent(items).data["resourceChanges"])
        assertNull(widget.copy(unlimited=true).toggleEvent(items).data["resourceChanges"])
    }

    @Test fun longRestReportsOnlyActualRecoveries() {
        val sheet=CharacterSheet("DND5",1,Json.parseToJsonElement("""{"values":{"lvl":{"level":2},
          "hp":{"current":3,"max":10,"hitDice":[{"die":"d8","total":2,"used":2}]},
          "spells":{"slot_pools":{"short_rest":[{"level":2,"total":2,"used":0}],
          "long_rest":[{"level":1,"total":3,"used":2}]}}}}""").jsonObject,5)
        val derived=DndDerivedValues(sheet,emptyMap()).tested()
        val events=prepareRest(derived,"long").events(derived,"long")
        assertEquals(listOf("spell_slot_changed","rest_completed"),events.map { it.type })
        assertEquals("long_rest",events.first().data.text("slotPool"))
        assertEquals(2,events.first().data["resourceChanges"].arrayValue().single().jsonObject["delta"].number())
        assertEquals(7,events.last().data["hpRecovered"].number())
        assertEquals(1,events.last().data["hitDiceRecovered"].number())
        assertTrue(RestResult(emptyList(),emptyList(),0).events(derived,"dawn").isEmpty())
    }

    @Test fun slotAndRestUseDistinctEventIdsAndOnlyTheChangedPool() {
        assertNull(slotChangeEvent("long_rest",1,3,1,1))
        val sheet=CharacterSheet("DND5",1,Json.parseToJsonElement("""{"values":{"lvl":{"level":2},
          "hp":{"current":9,"max":10,"hitDice":[{"die":"d8","total":2,"used":0}]},
          "spells":{"slot_pools":{"short_rest":[{"level":2,"total":2,"used":1}],
          "long_rest":[{"level":1,"total":3,"used":1}]}}}}""").jsonObject,5)
        val derived=DndDerivedValues(sheet,emptyMap()).tested()
        val result=prepareRest(derived,"short",mapOf("d8" to 1)) { 8 }
        val events=result.events(derived,"short")
        assertEquals(listOf("spell_slot_changed","rest_completed"),events.map { it.type })
        assertEquals("short_rest",events.first().data.text("slotPool"))
        assertEquals(1,events.first().data["resourceChanges"].arrayValue().single().jsonObject["delta"].number())
        assertEquals(1,events.last().data["hpRecovered"].number())
        assertEquals(1,events.last().data["hitDiceSpent"].arrayValue().single().jsonObject["count"].number())
        assertTrue(events.eventMetadata(null).isEmpty())
        val packet=events.eventMetadata("table").single()["events"].arrayValue()
        assertEquals(2,packet.map { it.jsonObject.text("clientActionId") }.distinct().size)
    }
}
