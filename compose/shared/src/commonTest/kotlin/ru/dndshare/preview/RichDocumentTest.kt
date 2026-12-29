package ru.dndshare.preview

import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextRange
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class RichDocumentTest {
    @Test fun deletingEqualLinkLabelsKeepsTheCorrectTarget() {
        val first = """<a href="/handbook/item/12">Посох</a>"""
        val second = """<a href="/handbook/item/54">Посох</a>"""
        val doc = richDocument("<p>$first$second</p>")
        assertEquals("ПосохПосох",doc.text)
        for (range in listOf(TextRange(0,5),TextRange(5,0))) {
            assertEquals("<p>$second</p>",doc.change("Посох",selection=range,caret=TextRange(0)).html())
        }
        assertEquals("<p>$first</p>",doc.change("Посох",selection=TextRange(5,10),caret=TextRange(5)).html())
        assertFailsWith<IllegalArgumentException> {
            doc.change("ПосоПосох",selection=TextRange(4,5),caret=TextRange(4))
        }
    }

    @Test fun replacementCanShareAPrefixWithTheSelectedRoll() {
        val a = formulaAtom("dice","1к6","Урон",null)
        val b = formulaAtom("dice","2к8","Урон",null)
        val doc = richDocument("").atom(0,0,a).atom(4,4,b)
        val changed = doc.change("Урон огнёмУрон",selection=TextRange(0,4),caret=TextRange(10))
        assertEquals("Урон огнём",changed.parts.first().text)
        assertNull(changed.parts.first().atom)
        assertEquals(b,changed.parts.last().atom)
        assertEquals("<p>Урон огнём"+b.html()+"</p>",changed.html())
    }

    @Test fun equalLettersKeepTheCorrectFormattingForTypingBackspaceAndDelete() {
        val doc = richDocument("<p><strong>А</strong><em>А</em>А</p>")
        val expected = "<p><strong>А</strong>А</p>"
        assertEquals(expected,doc.change("АА",selection=TextRange(2),caret=TextRange(1)).html())
        assertEquals(expected,doc.change("АА",selection=TextRange(1),caret=TextRange(1)).html())
        assertEquals("<p><strong>АА</strong><em>А</em>А</p>",
            doc.change("АААА",selection=TextRange(1),caret=TextRange(2)).html())
        val colored = richDocument("""<p>А<span style="color: #68b9ff"><em>А</em></span></p>""")
        assertEquals("""<p>А<span style="color: #68b9ff"><em>Б</em></span></p>""",
            colored.change("АБ",selection=TextRange(1,2),caret=TextRange(2)).html())
    }

    @Test fun fallbackForAutocorrectAndUtf16PreservesUnchangedRuns() {
        val doc = richDocument("<p>🎁<strong>🎁</strong> кот</p>")
        assertEquals("<p><strong>🎁</strong> кот</p>",
            doc.change("🎁 кот",selection=TextRange(2),caret=TextRange(0)).html())
        assertEquals("<p>🎁<strong>🎁</strong> кит</p>",
            doc.change("🎁🎁 кит",selection=TextRange(8),caret=TextRange(8)).html())
    }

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
