package ru.dndshare.client.character

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.*

class AttackEffectsTest {
    private fun obj(s:String)=Json.parseToJsonElement(s).jsonObject
    private val source=CatalogueItem(71,15,"Покров",data=obj("""{"end_on":["attack"],"on_end_effect":{"id":72}}"""))
    private val after=CatalogueItem(72,15,"След",data=obj("""{"duration":{"kind":"rounds","rounds":2}}"""))
    private val steady=CatalogueItem(73,15,"Свет",data=obj("""{"end_on":["spell_cast"]}"""))
    private val items=listOf(source,after,steady).associateBy { it.id }
    private val sheet=CharacterSheet("DND5",1,obj("""{"values":{"states":[
        {"uid":"temporary","effect_id":71},{"uid":"stay","effect_id":73}
    ]}}"""),2)
    private val request=SheetRollRequest("Проверка","attack")

    @Test fun ordinaryAttacksAndSpellAttacksEndSelectedEffectsInTheSameEdit() {
        for (intent in listOf(request,request.copy(spellKey="magic",sourceItemId=100))) {
            val result=assertNotNull(attackCompletion(sheet,items,intent,true,false))
            assertEquals(sheet.values["states"],result.before.single().value)
            val patches=result.patches.single()
            assertEquals(sheetPath("values","states"),patches.path)
            val next=patches.value.arrayValue().map { it.jsonObject }
            assertEquals(listOf(73L,72L),next.map { it["effect_id"].referenceId() })
            assertEquals("stay",next.first().text("uid"))
            assertEquals(71L,next.last()["source"].objectValue()["item_id"].referenceId())
            val saved=sheet.copy(data=applySheetPatches(sheet.data,result.patches))
            assertNull(attackCompletion(saved,items,intent,true,false))
            assertNull(rebaseSheetEdit(result,obj("""{"values":{"states":[]}}""")))
        }
    }

    @Test fun repeatLocalPreviewAndDamageNeverEndStatusesAgain() {
        assertNull(attackCompletion(sheet,items,request,true,true))
        assertNull(attackCompletion(sheet,items,request,false,false))
        assertNull(attackCompletion(sheet,items,request.copy(kind="damage",formula="1d8"),true,false))
        assertNull(attackCompletion(sheet,items,request.copy(kind="saving_throw"),true,false))
        assertFailsWith<IllegalArgumentException> { attackCompletion(sheet,items-after.id,request,true,false) }
    }

    @Test fun retainedConcentrationOnlyResumesAfterLastCompetingEffect() {
        val retained=obj("""{"effect_id":72,"uid":"a","external_only":true,"concentration":true}""")
        val b=obj("""{"effect_id":72,"uid":"b"}""")
        val c=obj("""{"effect_id":72,"uid":"c"}""")
        val before=listOf(retained,b,c)
        val oneLeft=withStatusEndEffects(before,listOf(retained,b),items)
        assertEquals(retained,oneLeft.first())
        val result=withStatusEndEffects(oneLeft,listOf(retained),items).single().jsonObject
        assertEquals(JsonObject(retained-"external_only"),result)
    }

    @Test fun separateSpellSavesUseTheirOwnDifficultyAndTheCorrectCast() {
        val spell=CatalogueItem(56,5,"Лабиринт",data=obj("""{"damage":{"save_manual":true,"save_ability":"dex",
            "dices":[{"count":1,"dice_id":"d8"}]},"rolls":[{"kind":"save","label":"Выход","save_ability":"int",
            "save_dc":12,"save_condition":"На выходе"}]}"""))
        val source=sheet.copy(data=obj("""{"values":{"lvl":{"level":4},"spells":{"tabs":[
            {"casting_ability":6,"spells":[{"key":"read","id":56}]}]}}}"""))
        val readout=spellReadout(source,"read",mapOf(56L to spell),HandbookMetadata(),testBook(source,mapOf(56L to spell)).getValue("read"))
        val held=obj("""{"id":"cast","spellId":56}""")
        val notices=spellSaveNotices(readout,held)
        assertEquals(listOf(2,4),notices.map { it.ability })
        assertEquals("Выход",notices.last().label)
        assertEquals(12,notices.last().dc)
        assertEquals("На выходе",notices.last().save.text("condition"))
        assertTrue(notices.all { it.data.text("castId")=="cast" && "result" !in it.data && "damageRoll" !in it.data })
        val auto=readout.copy(item=spell.copy(data=JsonObject(spell.data+
            ("damage" to JsonObject(spell.data["damage"].objectValue()-"save_manual")))))
        val separate=spellSaveNotices(auto,JsonObject(held+("spellId" to JsonPrimitive(57)))).single()
        assertEquals("Выход",separate.label)
        assertNull(separate.data["castId"])
    }
}
