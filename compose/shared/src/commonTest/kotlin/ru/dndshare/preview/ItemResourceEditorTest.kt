package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.preview.catalogue.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class ItemResourceEditorTest {
    private fun obj(text:String)=Json.parseToJsonElement(text).jsonObject
    private val item=CatalogueItem(2,19,"Жезл",data=obj("""{"attunement":"none","activation":"equipped","max_use":3,
        "confirmed_uses":[{"key":"pulse","title":"Импульс","confirm_label":"Попадание","resource_cost":1,"cooldown_dawns":2}],
        "last_charge":{"dice":"d20","failure_max":1,"consequence":"lose_magic"}}"""))

    @Test fun sectionsIncludeEverySchemaFieldExactlyOnceAndKeepExtensions() {
        val fields=listOf("activation","attunement","desc","weapon","armor_base","cost","use_resources",
            "initial_charges","max_use","dawn_recovery","confirmed_uses","unknown_extension")
            .map { key -> buildJsonObject { put("key",key) } }
        val sections=magicSections(fields)
        val all=sections.flatMap { it.second }
        assertEquals(fields.size,all.size)
        assertEquals(fields.toSet(),all.toSet())
        assertEquals(listOf("desc","attunement","activation"),sections.first().second.map { it.text("key") })
        assertEquals("unknown_extension",sections.last().second.single().text("key"))
    }

    @Test fun changingModeAndRestDoesNotLeaveIncompatibleSettings() {
        val fixed=obj("""{"max_use":5,"extra":42,"rollback_long_rest":true}""")
        val initial=stockModeChange(fixed,StockMode.Initial)
        assertEquals(StockMode.Initial,initial.stockMode())
        assertFalse("max_use" in initial)
        assertEquals(2..9,chargeRange(initial["initial_charges"].objectValue().text("formula")))
        assertNull(stockIssue(initial))
        val partial=shortRestChange(initial,"partial")
        assertEquals("1",partial.text("short_rest_recovery"))
        val full=shortRestChange(partial,"full")
        assertFalse("short_rest_recovery" in full)
        assertEquals(obj("""{"extra":42}"""),stockModeChange(full,StockMode.None))
        assertNotNull(stockIssue(stockModeChange(fixed,StockMode.Scaling)))
        assertNotNull(stockIssue(stockModeChange(fixed,StockMode.Stat)))
    }

    @Test fun invalidStockAndLastChargeCannotBeSaved() {
        for (bad in listOf(
            """{"initial_charges":{"mode":"fixed","value":101}}""",
            """{"initial_charges":{"mode":"roll","formula":"1d8-3"}}""",
            """{"initial_charges":{"mode":"roll","formula":"3d100"}}""",
            """{"max_use":4,"dawn_recovery":{"mode":"roll","formula":"1d0"}}""",
            """{"max_use":3,"last_charge":{"dice":"d4","failure_max":5,"consequence":"lose_magic"}}""",
            """{"max_use":3,"confirmed_uses":[{"title":"Удар","key":"hit","confirm_label":"Да","resource_cost":0}]}"""
        )) assertNotNull(stockIssue(obj(bad)),bad)
        assertNull(stockIssue(item.data))
    }

    @Test fun itemInstanceActivationSpendingCooldownAndPendingCheckMatchTheEditor() {
        val sheet=CharacterSheet("DND5",1,obj("""{"values":{"lvl":{"level":5},"weapon":[
            {"uid":"one","item_id":1,"magic_item_id":2,"params":{"magic":{"remaining":1}}}]}}"""),1)
        val items=mapOf(item.id to item)
        val entry=sheet.values["weapon"].arrayValue().first().objectValue()
        assertFalse(magicActive(item,entry,false,sheet))
        assertTrue(magicActive(item,entry,false,sheet,"carried"))
        assertFalse(magicActive(item.copy(data=JsonObject(item.data+("attunement" to JsonPrimitive("required")))),entry,true,sheet,"carried"))
        val patches=confirmItemUsePatches(sheet,items,"one","pulse")
        val after=sheet.copy(data=applySheetPatches(sheet.data,patches))
        assertTrue(lastChargeCheck(after,"one").isNotEmpty())
        assertEquals(2,confirmedItemUses(after,items,"one").single().cooldown)
        assertTrue(lastChargeCheck(sheet,"one").isEmpty())
    }

    @Test fun namedResourcesAndUsesPropagateTheirNewKeys() {
        val data=obj("""{"use_resources":[{"key":"pool","title":"Запас","max_use":2}],
            "confirmed_uses":[{"key":"pulse","title":"Импульс","resource_key":"pool","confirm_label":"Да","resource_cost":1}],
            "last_charge":{"resource_key":"pool","dice":"d6","failure_max":2,"consequence":"lose_magic"},
            "roll_triggers":[{"use_key":"pulse"}]}""")
        assertEquals("pool",stockDefaults(obj("{}"),data).text("resource_key"))
        val renamed=followRuleRename(data,obj(data.toString().replaceFirst("pool","new")),"use_resources",2)
        assertEquals(obj(data.toString().replace("pool","new")),renamed)
        assertNull(stockIssue(renamed))
        assertEquals(obj(data.toString().replace("pulse","hit")),
            followRuleRename(data,obj(data.toString().replaceFirst("pulse","hit")),"confirmed_uses",2))
    }

    @Test fun potionSelectionSendsOnlyTheChosenOption() {
        val potion=CatalogueItem(5,10,"Зелье",data=obj("""{"usable":{"healing":"2d4+2","choices":[{"key":"one","name":"Вариант"}]}}"""))
        val sheet=CharacterSheet("DND5",1,obj("""{"values":{"items":{"sections":[{"items":[{"uid":"p","item_id":5,"count":2}]}]}}}"""),1)
        val use=sheet.usableItem("items","p",potion)
        assertEquals(obj("""{"source":"items","entryUid":"p","optionKey":"one"}"""),use.fields("one"))
        assertFailsWith<IllegalArgumentException> { use.fields("unknown") }
    }
}
