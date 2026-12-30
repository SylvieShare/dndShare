package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class ImportedSpellBookTest {
    private fun obj(raw:String)=WireJson.parseToJsonElement(raw).jsonObject
    private val sheet=CharacterSheet("DND5",1,obj("""{"values":{"hp":{"current":9,"max":10},"spells":{
        "tabs":[null,"manual",{"key":"a","name":"Книга","spells":[]}],
        "grants":[null,{"key":"grant","tab_key":"a","id":9}],
        "slot_pools":{"long_rest":[null,{"level":1,"total":3,"used":2,"legacy":1},"left",{"future":true}],
            "short_rest":[null,{"level":2,"used":1},{"custom":"keep"},"legacy"]}}}}"""),1)
    private fun book(patches:List<SheetPatch>)=applySheetPatches(sheet.data,patches)["values"].objectValue()["spells"].objectValue()

    @Test fun changingOneTotalAndEditingOneTabDoNotRewriteTheirNeighbours() {
        val amounts=listOf(1,0,2,0,0,0,0,0,0)
        val result=book(sheet.configurePools(mapOf("long_rest" to amounts)))
        assertEquals(WireJson.parseToJsonElement("""[null,{"level":1,"total":1,"used":1,"legacy":1},"left",{"future":true},
            {"level":3,"total":2,"used":0}]"""),result["slot_pools"].objectValue()["long_rest"])
        val renamed=book(sheet.configureBook("a",BookConfig("Новая",null,"known",4)))
        assertEquals("Новая",renamed["tabs"].arrayValue()[2].jsonObject.text("name"))
        val patches=sheet.removeBook("a")
        val removed=book(patches)
        val changed=applySheetPatches(sheet.data,patches)
        val history=sheetHistoryStep(sheet.data,patches)
        assertEquals(sheet.data,applySheetPatches(changed,historyEdit(history,changed,false).patches))
        assertEquals(WireJson.parseToJsonElement("""[null,"manual"]"""),removed["tabs"])
        assertEquals(WireJson.parseToJsonElement("""[null,{"key":"grant","id":9}]"""),removed["grants"])
    }

    @Test fun ambiguousCirclesCannotBeSpentOrChangedButOtherCirclesStillWork() {
        val raw=obj("""{"values":{"spells":{"slot_pools":{"long_rest":[{"level":1,"total":3,"used":2},
            {"level":1,"total":1,"used":1},{"level":2,"total":2,"used":1},
            {"level":3,"total":"custom","used":4},{"level":10,"total":8,"used":1}]}}}}""")
        val mixed=sheet.copy(data=raw)
        val spell=CatalogueItem(81,5,"Свет",data=obj("""{"lvl":1}"""))
        val options=spellSlotOptions(mixed,spell,JsonObject(emptyMap()))
        assertEquals(listOf(2),options.map { it["level"].number() })
        assertFailsWith<IllegalStateException> { spellSlotUsedPatch(mixed,"long_rest",1,1) }
        val slots=mixed.values["spells"].objectValue()["slot_pools"].objectValue()["long_rest"].arrayValue()
        val totals=listOf(0,4,0,0,0,0,0,0,0)
        val update=mixed.configurePools(mapOf("long_rest" to totals)).single().value!!.jsonArray
        assertEquals(slots.filterIndexed { i,_ -> i!=2 },update.filterIndexed { i,_ -> i!=2 })
        assertEquals(obj("""{"level":2,"total":4,"used":1}"""),update[2])
        assertFailsWith<IllegalArgumentException> { mixed.configurePools(mapOf("long_rest" to listOf(1)+totals.drop(1))) }
    }

    @Test fun anOpaqueContainerCannotBeReplacedWithAnEmptyList() {
        val opaque=sheet.copy(data=obj("""{"values":{"spells":{"slot_pools":{"long_rest":{"custom":true}},"tabs":"custom"}}}"""))
        assertFailsWith<IllegalArgumentException> { opaque.configurePools(mapOf("long_rest" to List(9){1})) }
        assertFailsWith<IllegalArgumentException> { opaque.configureBook(null,BookConfig("Новая",null,"known",4)) }
    }

    @Test fun restOnlyTouchesRecognizedRowsIncludingLegacySpentCounts() {
        val updated=book(restPatches(DndDerivedValues(sheet,emptyMap()).tested(),obj("""{"kind":"short"}""")))
        assertEquals(WireJson.parseToJsonElement("""[null,{"level":2,"used":0},{"custom":"keep"},"legacy"]"""),
            updated["slot_pools"].objectValue()["short_rest"])
        assertEquals(sheet.values["spells"].objectValue()["slot_pools"].objectValue()["long_rest"],
            updated["slot_pools"].objectValue()["long_rest"])
    }
}
