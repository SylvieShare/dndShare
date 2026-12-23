package ru.dndshare.preview

import androidx.compose.ui.text.TextLinkStyles
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class RichDocumentTest {
    @Test fun inlineEditingRetainsColorsLinksAndNewTypingMarks() {
        val html = """<p><span style="color: #68b9ff">Лёд</span> <a href="/handbook/item/12">Посох</a></p>"""
        val original = richDocument(html)
        assertEquals("Лёд Посох", original.text)
        assertEquals(html, original.html())
        val changed = original.change(original.text + "!", setOf(Decoration.Bold))
        assertTrue(changed.html().endsWith("<strong>!</strong></p>"))
        assertEquals("#ff8989", richDocument(changed.paint(0, 3, "#ff8989").html()).parts.first().color)
        assertFails { original.paint(0, 3, "red;") }
    }

    @Test fun aHeadingKeepsFormattingWhenEdited() {
        val heading = richDocument("<h2>Путь <em>домой</em></h2>")
        assertEquals("<h2>Путь <em>домой!</em></h2>", heading.change(heading.text + "!").html())
        assertEquals("<p>А</p><h2>Б</h2><p>В</p>", richDocument("А\nБ\nВ").formatParagraph(2, 3, "h2"))
    }

    @Test fun formattingIsScopedToSelectionAndUserTextIsEscaped() {
        val doc = richDocument("<p>А &amp; <strong>Б</strong></p><p>Д</p>")
        assertEquals("А & Б\nД",doc.text)
        val next = doc.decorate(0,1,Decoration.Italic).change(doc.text+" <script>x</script>")
        val html = next.html()
        assertTrue(html.contains("<em>А</em>"))
        assertTrue(html.contains("<strong>Б</strong>"))
        assertTrue(html.contains("&lt;script&gt;"))
        assertFalse(html.contains("<script>"))
        assertEquals(next.text,richDocument(html).text)
        assertEquals(doc.text,richDocument(doc.html()).text)
        assertFalse(doc.decorate(4,5,Decoration.Bold).html().contains("strong"))
        assertEquals("🎉",richDocument("🎁").change("🎉").text)
        val complicated = "<ol><li><a href=\"/handbook/item/12\">См.</a></li></ol>"
        assertEquals(complicated+"<p>Примечание</p>",richDocument(complicated).change("Примечание").html())
    }

    @Test fun protectedNodesRoundTripAndCannotBeCutInHalf() {
        val atom = formulaAtom("dice","2к6 + 1","Жизнь ✨",null)
        val draft = richDocument("Лечение ").atom(8,8,atom)
        assertEquals("Лечение Жизнь ✨",draft.text)
        val roundtrip = richDocument(draft.html())
        val next = roundtrip.change("Другое "+roundtrip.text)
        val copy = next.parts.last().atom!!
        assertEquals("roll:2к6 + 1",inlineTarget(copy.kind,copy.payload))
        assertEquals(atom.html(),copy.html())
        assertFailsWith<IllegalArgumentException> { roundtrip.change(roundtrip.text.dropLast(1)) }
        assertEquals("Лечение ",roundtrip.atom(8,roundtrip.text.length,null).text)
        assertFails { formulaAtom("dice","1d6+oops","",null) }
        assertFails { formulaAtom("calculation","not_a_stat","",null) }
    }

    @Test fun spellFormulaHandlesZeroMissingAndNegativeAndDoesNotLeakIntoNextRecord() {
        val atom = formulaAtom("calculation","casting_mod","Временные хиты",null)
        val html = "<p>Получаете " + atom.html() + " до начала хода.</p>"
        val spell = SpellReadout(CatalogueItem(13,5,"Героизм",data=buildJsonObject { put("lvl",1) }),
            buildJsonObject { put("cast_level",4) },null,4,0,3,11,6,SpellModifiers(0,""))
        fun context(score: Int?): CalculationContext {
            val sheet = CharacterSheet("DND5",1,buildJsonObject {
                put("values",buildJsonObject {
                    if (score != null) put("INT",buildJsonObject { put("value",score) })
                })
            },1)
            return spell.descriptionContext(DndDerivedValues(sheet,emptyMap()))
        }
        fun display(ctx: CalculationContext) = annotatedDescription(html,TextLinkStyles(),ctx) {}.text
        for ((stat,result) in listOf(16 to 3,10 to 0,6 to -2)) {
            val text = display(context(stat))
            assertTrue(text.contains("Временные хиты"))
            assertTrue(text.contains("Интеллект = $result"),text)
        }
        assertFalse(display(context(null)).contains("="))
        assertFalse(display(CalculationContext()).contains("Интеллект"))
        assertFalse(display(CalculationContext()).contains("="))
        assertTrue(context(16).equation("cast_level + spell_attack").endsWith("= 7"))
        val changed = formulaAtom("calculation","max(1, casting_mod)","Хиты",atom)
        assertTrue(display(context(6)).contains("-2"))
        assertTrue(expandCalculations(changed.html(),context(6)).contains("= 1"))
    }
}
