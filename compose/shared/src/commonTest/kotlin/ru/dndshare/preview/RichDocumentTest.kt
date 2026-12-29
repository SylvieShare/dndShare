package ru.dndshare.preview

import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextRange
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class RichDocumentTest {
    @Test fun toolbarShowsCommonMarksOfTheActualSelection() {
        val doc=richDocument("<p>А<strong>Б<em>В</em></strong></p><p><strong>Г</strong></p>")
        assertEquals(setOf(Decoration.Bold),doc.marksAt(TextRange(1,3)))
        assertEquals(setOf(Decoration.Bold),doc.marksAt(TextRange(5,1)))
        assertEquals(setOf(Decoration.Bold,Decoration.Italic),doc.marksAt(TextRange(3,2)))
        assertTrue(doc.marksAt(TextRange(0,3)).isEmpty())
        assertTrue(doc.marksAt(TextRange(1)).isEmpty())
    }

    @Test fun insertionSelectionUsesUtf16OffsetsAcrossParagraphsAndAdjacentLabels() {
        val link="""<a href="/handbook/item/12">Посох</a>"""
        val later="""<a href="/handbook/item/54">Посох</a>"""
        val doc=richDocument("<p>🎲 $link$later</p><p>$link</p>")
        val entries=doc.insertions()
        assertEquals(listOf(1,1,2),entries.map { it.line })
        assertEquals(listOf(TextRange(3,8),TextRange(8,13),TextRange(14,19)),entries.map { it.range })
        assertEquals(0,entries.activeIndex(TextRange(0)))
        assertEquals(0,entries.activeIndex(TextRange(8,3)))
        assertEquals(1,entries.activeIndex(TextRange(8)))
        assertEquals(1,entries.activeIndex(TextRange(13,8)))
        assertEquals(2,entries.activeIndex(TextRange(doc.text.length)))
        assertEquals("/handbook/item/54",entries[1].detail)
        assertEquals("/handbook/item/12",entries[2].detail)
    }

    @Test fun editingOneOfTwoRollsPreservesStyleAndLeavesTheOtherFormulaAlone() {
        val a=formulaAtom("dice","1d6","Урон",null)
        val b=formulaAtom("dice","2d8","Урон",null)
        val doc=richDocument("").atom(0,0,a).atom(4,4,b)
            .decorate(4,8,Decoration.Bold).paint(4,8,"#68b9ff")
        val entries=doc.insertions()
        assertEquals(listOf("1d6","2d8"),entries.map { it.detail })
        val selected=entries[1]
        val replacement=formulaAtom("dice","2d10","Урон огнём",b)
        val edited=doc.atom(selected.range.min,selected.range.max,replacement)
        assertEquals("<p>"+a.html()+"""<span style="color: #68b9ff"><strong>"""+
            replacement.html()+"</strong></span></p>",edited.html())
        assertEquals(listOf("1d6","2d10"),richDocument(edited.html()).insertions().map { it.detail })
        assertEquals("<p>"+a.html()+"</p>",doc.atom(4,8,null).html())
    }

    @Test fun unchangedLinkRetainsItsOriginalMetadata() {
        val source="""<p><a href="/handbook/item/12" title="Контекст" target="_blank">Посох</a></p>"""
        val doc=richDocument(source)
        val link=doc.insertions().single()
        assertSame(doc,doc.atom(0,5,link.atom.copy(raw=null)))
        assertEquals(source,doc.html())
    }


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
