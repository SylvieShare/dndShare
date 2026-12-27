package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.catalogue.*

class WeaponPropertyEditorTest {
    private fun obj(raw:String)=Json.parseToJsonElement(raw).jsonObject
    private val item = CatalogueItem(2,19,"Клинок",data=obj("""{"attunement":"none","weapon":{"base_item_id":1,"magic_bonus":2},
        "max_use":3,"weapon_bonus_transfer":{"title":"Защита"},
        "selected_target":{"title":"Метка","duration_dawns":7,"cooldown_dawns":2,"damage":{"dice":"d8","dice_count":1,"damage_type":2}},
        "weapon_uses":[{"title":"Вспышка","key":"flash","attack_mode":"thrown","range_ft":90,"resource_cost":1,"steps":[
          {"title":"Линия","key":"line","kind":"damage","dice":"d6","dice_count":2,"damage_type":2,
           "area":{"shape":"line","width_ft":5},"save":{"ability":2,"dc":13,"half":true}},
          {"title":"Удар","key":"hit","kind":"weapon_damage","dice":"d8","dice_count":1,"damage_type":2}]}]}"""))
    private val sheet = CharacterSheet("DND5",1,obj("""{"values":{"lvl":{"level":5},"weapon":[
        {"uid":"one","item_id":1,"magic_item_id":2,"params":{"magic":{"remaining":3}}},
        {"uid":"two","item_id":1,"magic_item_id":2,"params":{"magic":{"remaining":3}}}]}}"""),1)
    private val items = mapOf(1L to CatalogueItem(1,1,"Меч",data=obj("""{"attacks":[{"count":1,"dice_id":"d6","type":1}]}""")),2L to item)

    @Test fun stepsMatchTheSheetAndOnlyChargeOneInstance() {
        assertNull(weaponPropertyIssue(item.data))
        val plan=startWeaponUse(sheet,"one","flash",items,HandbookMetadata())
        val steps=plan.event.objectRows("steps")
        assertEquals(listOf("line","hit"),steps.map { it.text("key") })
        assertEquals(90,steps[0]["area"].objectValue()["length_ft"].number())
        assertEquals(steps[0].text("expression"),steps[0].text("critical_expression"))
        assertTrue("2d8" in steps[1].text("critical_expression"))
        val next=sheet.copy(data=applySheetPatches(sheet.data,plan.patches))
        assertEquals(listOf(2,3),inventoryInstances(next).map { it.first["params"].objectValue()["magic"].objectValue()["remaining"].number() })
    }

    @Test fun targetAndDefenseTransferBelongToOneInstance() {
        val patches=selectedTargetPatch(sheet,items,"one","declare",obj("""{"name":"Грифон"}"""))
        val marked=sheet.copy(data=applySheetPatches(sheet.data,patches))
        val targets=selectedWeaponTargets(marked,items).associateBy { it.uid }
        assertEquals(7,targets.getValue("one").state["dawns_left"].number())
        assertTrue(targets.getValue("two").available)
        val moved=marked.copy(data=applySheetPatches(marked.data,weaponBonusTransferPatch(marked,items,"one",2)))
        assertEquals(listOf(2,0),inventoryInstances(moved).map { weaponBonusTransfer(moved,it.first,item)!!.value })
        fun attack(current:CharacterSheet) = requireNotNull(weaponReadout(current,inventoryInstances(current).first().first,items,HandbookMetadata()))
        assertEquals(2,attack(marked).attack-attack(moved).attack)
        assertEquals(2,attack(marked).damageBonus-attack(moved).damageBonus)
        assertEquals(2,transferArmorRules(moved,items).single().rule["value"].number())
        assertFailsWith<IllegalArgumentException> { weaponBonusTransferPatch(marked,items,"one",3) }
    }

    @Test fun invalidShapesChargesAndKeysAreRejected() {
        val use=item.data.objectRows("weapon_uses").single()
        val line=use.objectRows("steps").first()
        val changed=changedField(line,19,"weapon_uses.steps.kind",JsonPrimitive("weapon_damage"))
        assertFalse("save" in changed || "area" in changed)
        assertEquals(line["save"],weaponGroupDefaults("weapon_uses.steps.save",emptyList()))
        assertEquals(line["area"],weaponGroupDefaults("weapon_uses.steps.area",emptyList()))
        assertNotNull(weaponUseIssue(JsonObject(use+("steps" to JsonArray(listOf(line,line))))))
        for ((key,n) in listOf("dc" to 100,"width_ft" to 0,"dice_count" to -1)) {
            val invalid=if (key=="dc") JsonObject(line+("save" to obj("""{"ability":2,"dc":100}""")))
                else if (key=="width_ft") JsonObject(line+("area" to obj("""{"shape":"line","width_ft":0}""")))
                else JsonObject(line+(key to JsonPrimitive(n)))
            assertNotNull(weaponUseIssue(JsonObject(use+("steps" to JsonArray(listOf(invalid))))))
        }
        assertNotNull(weaponPropertyIssue(JsonObject(item.data-"max_use")))
        assertNull(weaponUseIssue(weaponCost(use,item.data,false)))
        assertNotNull(weaponPropertyIssue(JsonObject(item.data-"weapon")))
        assertNotNull(selectedTargetIssue(obj("""{"title":"Цель","duration_dawns":1}""")))
    }
}
