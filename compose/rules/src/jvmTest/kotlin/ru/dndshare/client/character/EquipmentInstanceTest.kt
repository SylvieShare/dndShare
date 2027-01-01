package ru.dndshare.client.character

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.*

class EquipmentInstanceTest {
    private fun obj(text:String)=Json.parseToJsonElement(text).jsonObject
    private val source=CharacterSheet("DND5",1,obj("""{"values":{"lvl":{"level":5},"items":{"equipped":[],
        "sections":[{"id":"bag","name":"Сумка","items":[{"uid":"other","count":1}],"slots":{"other":0}}]}}}"""),3)
    @Test fun customItemRetainsPresetWeightAndOtherFields() {
        val fields=ManualItem("Мел","Белый","0,25",true,8L)
        val add=inventoryInsertPatch(source,"bag",1,null,fields.name,3,manual=fields)
        val first=source.copy(data=applySheetPatches(source.data,listOf(add)))
        val row=first.values["items"].objectValue()["sections"].arrayValue()[0].jsonObject["items"].arrayValue().last().jsonObject
        assertEquals(8L,row["icon_preset_id"].referenceId())
        assertEquals(0.75,inventoryItemEconomy(null,row).weight)
        val change=first.editManualItem(row,fields.copy(name="Новый мел",icon=null))
        val next=applySheetPatches(first.data,change)
        val newRow=sheetValue(next,inventoryInstancePath(first,row.text("uid"))).objectValue()
        assertNull(newRow["icon_preset_id"].referenceId())
        assertEquals("Новый мел",newRow["override"].objectValue().text("name"))
        assertEquals(3,newRow["count"].number())
        assertFalse(fields.copy(weight="NaN").valid)
        assertFalse(fields.copy(weight="-1").valid)
    }

    private val base=CatalogueItem(21,12,"Кольчуга",data=obj("""{"armor":{"ac":13,"use_dex":false},"stealth_disadvantage":true,"strength_required":12}"""))
    private val cloak=CatalogueItem(22,19,"Звёздный плащ",data=obj("""{"armor_base":{"allowed_base_item_ids":[21],"magic_bonus":2},
        "attunement":"required","activation":"equipped","initial_charges":{"mode":"fixed","value":4}}"""))
    private val standard=CatalogueItem(28,1,"Клинок",data=obj("""{"attacks":[{"dice_id":"d8","count":1}]}"""))
    private val relic=CatalogueItem(29,19,"Светоч",data=obj("""{"attunement":"none","activation":"equipped",
        "weapon":{"base_item_id":28,"magic_bonus":3},"weapon_bonus_transfer":{"title":"Защитное сияние"}}"""))
    private val items=listOf(base,cloak,standard,relic).associateBy { it.id }
    private val meta=HandbookMetadata()
    private val armor=MagicEquipmentKind.Armor
    private val empty=buildJsonObject {}
    private fun form(item:CatalogueItem,bases:Map<MagicEquipmentKind,Long>,before:JsonObject?=null)=
        configureMagicItem(source,item,before,bases,empty,emptyMap(),items,meta)
    private fun CharacterSheet.apply(patches:List<SheetPatch>)=copy(data=applySheetPatches(data,patches))
    private fun CharacterSheet.add(item:CatalogueItem,n:Int,entry:JsonObject)=
        apply(listOf(inventoryInsertPatch(this,"bag",3,item,"",n,customized=entry)))
    private fun CharacterSheet.get(uid:String)=requireNotNull(inventoryEntry(values["items"].objectValue(),uid))

    @Test fun missingOrIneligibleBaseNeverCreatesAReinterpretedInstance() {
        assertFailsWith<IllegalArgumentException> { form(cloak,emptyMap()) }
        assertFailsWith<IllegalArgumentException> { form(cloak,mapOf(armor to 28L)) }
        val stale=obj("""{"uid":"old","item_id":22,"params":{"armor_base_item_id":21}}""")
        assertFailsWith<IllegalArgumentException> { form(cloak,mapOf(armor to 26L),stale) }
        assertFalse(eligibleMagicEquipmentBase(cloak,base.copy(id=64),armor))
        assertTrue(eligibleMagicEquipmentBase(cloak,base,armor))
        assertTrue(canEquipInventoryItem(cloak))
        assertFalse(canEquipInventoryItem(relic))
        assertFalse(canEquipInventoryItem(standard))
    }

    @Test fun copiesHaveSeparateSlotsAttunementAndResources() {
        val configured=form(cloak,mapOf(armor to 21L))
        val added=source.add(cloak,3,configured)
        val rows=inventorySpaceEntries(added.values["items"].objectValue(),"bag").drop(1)
        assertEquals(3,rows.size)
        assertEquals(3,rows.map { it.text("uid") }.distinct().size)
        val locations=added.values["items"].objectValue()["sections"].arrayValue().single().objectValue()["slots"].objectValue()
        assertEquals(listOf(3,1,2),rows.map { locations[it.text("uid")].number() })
        val uid=rows.first().text("uid")
        val equipped=added.apply(inventoryActionPatches(added,uid,"inventory-equip",empty,items))
        val next=equipped.apply(listOf(attunePatch(equipped,uid,items,true)))
        val entry=next.get(uid)
        assertTrue(magicActive(cloak,entry,true,next))
        assertFalse(magicActive(cloak,next.get(rows[1].text("uid")),true,next))
        assertEquals(4,entry["params"].objectValue()["magic"].objectValue()["remaining"].number())
        assertEquals(3,next.values["items"].objectValue()["sections"].arrayValue().first().objectValue()["slots"].objectValue()[uid].number())
        assertFailsWith<IllegalArgumentException> {
            inventoryActionPatches(next,uid,"inventory-count",obj("""{"delta":1}"""),items)
        }
        assertEquals(1,entry["count"].number())
        assertEquals(JsonPrimitive(true),DndDerivedValues(next,items).tested().armor.body?.data?.get("stealth_disadvantage"))
        assertEquals(13,DndDerivedValues(equipped,items).tested().armor.body?.data?.get("armor").objectValue()["ac"].number())
        assertEquals(15,DndDerivedValues(next,items).tested().armor.body?.data?.get("armor").objectValue()["ac"].number())
    }

    @Test fun missingBaseIsFilledOnlyOnceWithoutChangingStock() {
        val old=obj("""{"uid":"item","item_id":22,"count":1,"params":{"other":7,"magic":{
            "max_use":4,"remaining":1,"attuned":true,"widget_states":{"k":"ok"}}}}""")
        val next=form(cloak,mapOf(armor to 21L),old)
        assertEquals(old["params"].objectValue()["magic"],next["params"].objectValue()["magic"])
        assertEquals(7,next["params"].objectValue()["other"].number())
        assertEquals(21L,chosenBase(cloak,next,armor))
        assertEquals("item",next.text("uid"))
    }

    @Test fun gameSlotAndBackPreserveIdentityAndTransferOnlyWhileEquipped() {
        val entry=form(relic,emptyMap())
        assertEquals(28L,entry["item_id"].referenceId())
        assertEquals(29L,entry["magic_item_id"].referenceId())
        val direct=source.apply(listOf(source.addMagicAttack(entry,relic))).values["weapon"].arrayValue().single().objectValue()
        assertEquals(29L,direct["magic_item_id"].referenceId())
        assertTrue(direct.text("uid").isNotBlank())
        assertFailsWith<IllegalArgumentException> { source.addMagicAttack(entry,cloak) }
        val inventory=source.add(relic,1,entry)
        val uid=inventorySpaceEntries(inventory.values["items"].objectValue(),"bag").last().text("uid")
        val equipped=inventory.apply(inventory.equipAttack(uid,items))
        assertNull(inventoryEntry(equipped.values["items"].objectValue(),uid))
        assertEquals(uid,equipped.values["weapon"].arrayValue().single().objectValue().text("uid"))
        val moved=equipped.apply(weaponBonusTransferPatch(equipped,items,uid,2))
        assertEquals(2,transferArmorRules(moved,items).single().rule["value"].number())
        val returned=moved.apply(moved.returnAttackToBag(uid))
        assertEquals(29L,returned.get(uid)["magic_item_id"].referenceId())
        assertTrue(transferArmorRules(returned,items).isEmpty())
        assertEquals(2,returned.get(uid)["params"].objectValue()["magic"].objectValue()["bonus_transfer"].number())
    }

    @Test fun takingWeaponsOutOfAStackKeepsTheBagSlotAndCopiesInstanceFields() {
        var current=source.copy(data=obj("""{"values":{"items":{"equipped":[],"sections":[
            {"id":"bag","name":"Сумка","slots":{"blade:one":3},"items":[
                {"uid":"blade:one","item_id":28,"count":3,"params":{"custom":2},"override":{"name":"Мой меч"}}]}]}}}"""))
        val original=inventorySpaceEntries(current.values["items"].objectValue(),"bag").last()
        val uid=original.text("uid")
        repeat(3) { taken ->
            current=current.apply(current.equipAttack(uid,items))
            val stock=inventoryEntry(current.values["items"].objectValue(),uid)
            if(taken<2) {
                assertEquals(2-taken,stock?.get("count").number())
                val bag=current.values["items"].objectValue()["sections"].arrayValue().single().objectValue()
                assertEquals(3,bag["slots"].objectValue()[uid].number())
            } else assertNull(stock)
        }
        val equipped=current.values["weapon"].arrayValue().map { it.jsonObject }
        assertEquals(3,equipped.map { it.text("uid") }.distinct().size)
        assertEquals(uid,equipped.last().text("uid"))
        assertTrue(equipped.all { "count" !in it && it["params"]==original["params"] && it["override"]==original["override"] })
    }

    @Test fun unconfiguredMagicWeaponKeepsTheOriginalInventoryAndWeaponRows() {
        val template=CatalogueItem(71,19,"Знак клинка",data=obj("""{"weapon":{"allowed_base_item_ids":[28]}}"""))
        val current=source.copy(data=obj("""{"values":{"weapon":[],"items":{"equipped":[],"sections":[
            {"id":"bag","name":"Сумка","slots":{"relic":3},"items":[{"uid":"relic","item_id":71,"count":1}]}]}}}"""))
        assertFailsWith<IllegalArgumentException> { current.equipAttack("relic",items+(71L to template)) }
        assertNotNull(inventoryEntry(current.values["items"].objectValue(),"relic"))
        assertTrue(current.values["weapon"].arrayValue().isEmpty())
    }

    @Test fun removingManualWeightKeepsTheOtherFieldsAndRejectsAnInvalidValue() {
        val manual=ManualItem("Мел","Белый","1,5",true,8L)
        val current=source.apply(listOf(inventoryInsertPatch(source,"bag",3,null,manual.name,2,manual=manual)))
        val row=inventorySpaceEntries(current.values["items"].objectValue(),"bag").last()
        val initial=ManualItem.read(row)
        assertEquals(8L,initial.icon)
        val adjusted=current.apply(current.editManualItem(row,initial.copy(weight="2,75")))
        val heavier=adjusted.get(row.text("uid"))
        assertEquals(5.5,inventoryItemEconomy(null,heavier).weight)
        val cleared=adjusted.apply(adjusted.editManualItem(heavier,ManualItem.read(heavier).copy(weight="")))
            .get(row.text("uid"))
        assertFalse("weight" in cleared["override"].objectValue())
        assertEquals(JsonPrimitive(true),cleared["override"].objectValue()["consumable"])
        assertEquals(row["params"],cleared["params"])
        assertEquals(row["icon_preset_id"],cleared["icon_preset_id"])
        for (invalid in listOf("-1","NaN","Infinity","oops"))
            assertFailsWith<IllegalArgumentException> { current.editManualItem(row,initial.copy(weight=invalid)) }
    }

    @Test fun writeInputsForBrowserRuleComparison() {
        val configured=form(cloak,mapOf(armor to 21L))
        val added=source.add(cloak,3,configured)
        val uid=inventorySpaceEntries(added.values["items"].objectValue(),"bag")[1].text("uid")
        val equipped=added.apply(inventoryActionPatches(added,uid,"inventory-equip",empty,items))
        val active=equipped.apply(listOf(attunePatch(equipped,uid,items,true)))
        val basic=form(relic,emptyMap())
        val stock=source.add(relic,1,basic)
        val selected=inventorySpaceEntries(stock.values["items"].objectValue(),"bag").last().text("uid")
        val ready=stock.apply(stock.equipAttack(selected,items))
        val transfer=ready.apply(weaponBonusTransferPatch(ready,items,selected,2))
        val result=buildJsonObject {
            put("catalogue",WireJson.encodeToJsonElement(items.values.toList()))
            put("configured",configured)
            put("packed",added.values)
            put("id",uid)
            put("equipped",equipped.values)
            put("active",active.values)
            put("armor",requireNotNull(DndDerivedValues(active,items).tested().armor.body).data)
            put("setup",basic)
            put("ready",ready.values)
            put("selected",selected)
            put("transfer",transfer.values)
        }
        val file=java.nio.file.Path.of("build/test-equipment/client.json")
        java.nio.file.Files.createDirectories(file.parent)
        java.nio.file.Files.writeString(file,result.toString())
        ru.dndshare.testing.verifyRules("equipment", result)
    }
}
