package ru.dndshare.client.character

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.*

class SpellProjectionTest {
    private val book=Json.parseToJsonElement("""{"values":{
        "lvl":{"level":5},"notes":"private notes","ava":{"url":"not-for-the-engine"},
        "INT":{"value":{"base":12}},"WIS":{"value":9},
        "states":[{"uid":"focus","effect_id":601,"params":{"mind":19}}],
        "spells":{"tabs":[
            {"key":"a","casting_ability":4,"spells":[{"key":"first","id":123}]},
            {"key":"b","casting_ability":5,"save_bonus":2,"spells":[{"key":"other","id":123}]}
        ],"grants":[{"id":124,"source":{"id":17},"key":"gift","tab_key":"a"}]}
    }}""").jsonObject
    private val sheet=CharacterSheet("DND5",1,book,2)
    private fun item(id:Long,type:Long,raw:String)=CatalogueItem(id,type,"Тест",data=Json.parseToJsonElement(raw).jsonObject)
    private val items=listOf(item(123,5,"{}"),item(124,5,"""{"damage":{"save_dc":16}}"""),
        item(601,15,"""{"derived_effects":[{"kind":"ability_minimum","ability_ids":[4],"value_parameter":"mind"}]}""")
    ).associateBy { it.id }

    @Test fun tabsAndGiftsKeepTheirOwnValues() {
        val spells=testBook(sheet,items)
        assertEquals(15,spells.getValue("first").save)
        assertEquals(12,spells.getValue("other").save)
        assertEquals(16,spells.getValue("gift").save)
        assertEquals(15,spells.getValue("gift").calculated)
        val now=sheet.copy(data=JsonObject(book+("values" to JsonObject(sheet.values-"states"))))
        assertEquals(12,testBook(now,items).getValue("first").save)
        assertEquals(15,spells.getValue("first").save)
    }

    @Test fun noSilentNumbersForMissingEffectsOrIncompleteResponses() {
        assertFailsWith<IllegalStateException> { testBook(sheet,items-601L) }
        var sent=""
        assertFailsWith<IllegalStateException> {
            runBlocking { SheetProjection(DndDerivedValues(sheet,items)).calculate { input ->
                sent=input
                """{"version":1,"spells":{}}"""
            } }
        }
        assertFalse("private notes" in sent)
        assertFalse("not-for-the-engine" in sent)
        assertTrue("mind" in sent)
    }
}
