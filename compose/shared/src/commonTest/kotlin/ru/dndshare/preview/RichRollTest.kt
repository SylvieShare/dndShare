package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class RichRollTest {
    private fun dice(formula:String,label:String="Урон")=RichAtom("dice",buildJsonObject {
        put("formula",formula)
    },label).html()

    @Test fun averageIsOptionalAndDoesNotAlterTheRollOrDuplicateALegacyTitle() {
        val atom=editedDice(" 2к6 + 1 "," Урон ","7,5",null)
        assertEquals("Урон: 2к6 + 1 или 7.5",atom.label)
        assertEquals(7.5,atom.payload.getValue("average").jsonPrimitive.double)
        assertEquals("Урон",atom.diceCaption())
        val changed=editedDice("d8","Лечение","4",atom)
        assertEquals("Лечение: d8 или 4",changed.label)
        assertEquals("Лечение",descriptionRolls(changed.html()).single().label)
        val plain=editedDice("d8","","",changed)
        assertEquals("d8",plain.label)
        assertNull(plain.payload["label"])
        assertNull(plain.payload["average"])
        assertEquals("",plain.diceCaption())
        assertEquals("Урон",RichAtom("dice",plain.payload,"Урон").diceCaption())
        assertFailsWith<IllegalArgumentException> { editedDice("d8","","NaN",null) }
        assertFailsWith<IllegalArgumentException> { editedDice("5","","5",null) }
    }

    @Test fun menuReadsTheSameNodesAsTheParagraphAndIgnoresInvalidContent() {
        val html="<p>"+dice("2к6 + d4 − 2")+"</p><blockquote>"+dice("2D6 + 1д4 - 2")+
            "</blockquote><table><tr><td>"+dice("2d6 + 1d4 - 2","Разведка")+"</td></tr></table>"+
            dice("2001d6")+dice("0d6")+dice("2d1")+dice("1d6 + ???")+dice("5")+
            "<script>"+dice("d12")+"</script>"
        val options=descriptionRolls(html)
        assertEquals(listOf("Урон","Разведка"),options.map { it.label })
        assertEquals("2d6+d4-2",options.first().expression)
        assertTrue(options.first().width<=InlineRollWidth)
        val rolled=rollDice(options.first().formula) { sides -> sides }
        assertEquals(listOf(6,6,4),rolled.dice)
        assertEquals(14,rolled.total)
        assertEquals(listOf("+","+","-"),rolled.parts.map { it.text("operator") })
    }

    @Test fun localFormulasKeepSourceAndNeverTurnIntoAnAttackOrSpendASlot() {
        val item=CatalogueItem(72,19,"Зелье",data=buildJsonObject {
            put("usable",buildJsonObject { put("healing","2к4 + 2");put("temporary_hp","1д8") })
        })
        val origin=RichRollOrigin(item,"Выпить")
        val roll=descriptionRolls(dice("2d4+2","Лечение")).single()
        val request=origin.request(roll)
        assertEquals("Выпить · Лечение",request.title)
        assertEquals("heal",request.kind)
        assertEquals("temporary_hp",origin.kind(descriptionRolls(dice("d8")).single()))
        assertEquals("formula",origin.kind(descriptionRolls(dice("d8+1")).single()))
        assertNull(request.spellOptions)
        assertNull(request.weaponOptions)
        assertFalse(request.repeatable)
        val sheet=CharacterSheet("DND5",7,buildJsonObject { put("values",buildJsonObject {}) },1)
        val result=rollSheet(request,DndDerivedValues(sheet,emptyMap()))
        assertEquals(2,result.rolls.size)
        assertEquals(result.rolls.sum()+2,result.total)
        assertNull(result.selected)
        val event=diceEventData(request,result)
        assertEquals(72L,event["source"].objectValue()["itemId"].referenceId())
        assertEquals("Зелье",event["source"].objectValue().text("name"))
        assertNull(event["attackRoll"])
        assertNull(event["damageRoll"])
        assertEquals(JsonArray(result.parts),event["result"].objectValue()["parts"])
    }

    @Test fun sourceCannotBeForgedByAnInlinePayloadAndLongExpressionsStayReadable() {
        val data=buildJsonObject {
            put("formula","d6{Огонь|#ff1100}+2d8+3d4+d20+d12+d6+d4")
            put("label","Испытание")
            put("sourceItemId",42)
        }
        val roll=assertNotNull(richRoll(data,"Надпись"))
        assertEquals("Испытание",roll.label)
        assertEquals("Огонь",roll.parts.first().label)
        assertEquals("#ff1100",roll.parts.first().color)
        assertTrue(roll.width>InlineRollWidth)
        assertNull(RichRollOrigin().request(roll).sourceItemId)
        assertNull(richRoll(buildJsonObject { put("formula","d6+".repeat(30)+"1") },""))
    }
}
