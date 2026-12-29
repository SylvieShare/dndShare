package ru.dndshare.preview

import kotlin.test.*

class RichBlocksTest {
    @Test fun nestedQuoteEditingPreservesAdjacentParagraphsRollsAndLinks() {
        val link="""<a href="/handbook/item/12">Посох</a>"""
        val roll=formulaAtom("dice","2d8","Урон",null).html()
        val inner="<p>Первая строка $link</p><blockquote><p>Вторая $roll</p></blockquote><p>Далее</p>"
        val document="<p>До</p><blockquote>$inner</blockquote><p>После</p>"
        val outer=richBlocks(document)[1]
        assertEquals(inner,outer.block.rows.single().single())
        val nested=richBlocks(inner)[1]
        assertEquals("blockquote",nested.block.tag)
        val changed=nested.block.withCell(0,0,"<p>Новая $roll</p>")
        val updated=changeBlock(inner,nested,changed)
        val result=changeBlock(document,outer,outer.block.withCell(0,0,updated))
        assertEquals(document.replace("Вторая","Новая"),result)
        assertEquals(3,richBlocks(result).size)
        assertEquals("<p>Первая строка $link</p><p>Далее</p>",changeBlock(inner,nested,null))
    }

    @Test fun deeplyNestedOrUnbalancedQuotesRemainProtected() {
        fun nested(n:Int)="<blockquote>".repeat(n)+"Текст"+"</blockquote>".repeat(n)
        assertEquals("blockquote",richBlocks(nested(MaxQuoteDepth)).single().block.tag)
        for (invalid in listOf(nested(MaxQuoteDepth+1),"<blockquote><blockquote>Текст</blockquote>",
            "<blockquote><p><blockquote>Текст</blockquote></p></blockquote>")) {
            assertTrue(richBlocks(invalid).isEmpty())
            assertNull(richSections(invalid).single().editable)
        }
    }


    @Test fun protectedFragmentsStayInPlaceBeforeBetweenAndAfterEditableBlocks() {
        val a="""<p dir="ltr">Старая записка · <a href="/handbook/item/54">Посох</a></p>"""
        val b="<pre>  Линия 1\n  Линия 2</pre>"
        val c="""<p title="старое">Не менять</p>"""
        val table="<table><tr><td>А</td></tr></table>"
        val source=a+"<p>Пометка</p>"+b+table+c
        val parts=richSections(source)
        assertEquals(listOf(a,"<p>Пометка</p>",b,table,c),parts.map { source.substring(it.range) })
        assertEquals(listOf(null,"p",null,"table",null),parts.map { it.editable?.block?.tag })
        assertEquals(a+b+table+c,changeBlock(source,parts[1].editable,null))
        val grid=requireNotNull(parts[3].editable)
        assertEquals(source.replace("А</td>","Б</td>"),changeBlock(source,grid,grid.block.withCell(0,0,"Б")))
        val review=richSections(source,listOf(grid))
        assertEquals(listOf(a+"<p>Пометка</p>"+b,table,c),review.map { source.substring(it.range) })
        assertNull(richSections(a).single().editable)
        assertTrue(richSections("  \n ").isEmpty())
    }


    @Test fun cellsWithParagraphsKeepBreaksLinksAndNeighbouringMarkup() {
        val link="""<a href="/handbook/item/12">Посох</a>"""
        val original="<p>А<br>Б</p>\n  <p></p><p>$link</p>"
        val roll=formulaAtom("dice","2d8","Урон",null).html()
        val source="<table><tr><td>$original</td><td><p>$roll</p></td></tr></table>"
        val part=richBlocks(source).single()
        val cell=richDocument(part.block.rows[0][0])
        assertEquals("А\nБ\n\nПосох",cell.text)
        assertEquals(original,cell.html())
        val edited=cell.change("В"+cell.text.drop(1)).html()
        val changed=part.block.withCell(0,0,richCellContent(original,edited))
        val result=changeBlock(source,part,changed)
        assertEquals(source.replace("А<br>Б","В<br>Б"),result)
        assertEquals(changed,richBlocks(result).single().block)
        assertEquals("<p>$roll</p>",richCellContent("<p>А</p>","<p>$roll</p>"))
        assertEquals(roll,richCellContent("А","<p>$roll</p>"))
        assertEquals(original,richCellContent("А",original))
    }

    @Test fun listsAndQuotesKeepInnerParagraphsWithoutEnablingNestedGrids() {
        val source="<ol><li><p>Раз</p><ul><li><p>Два</p></li></ul></li></ol><blockquote><p>Три</p></blockquote>"
        val parts=richBlocks(source)
        assertEquals(2,parts.size)
        assertEquals(1,parts.first().block.level(1).depth)
        assertEquals("<p>Два</p>",parts.first().block.rows[1][0])
        val quote=parts.last()
        assertEquals(source.replace("Три","Четыре"),changeBlock(source,quote,quote.block.withCell(0,0,"<p>Четыре</p>")))
        for (invalid in listOf("<p><p>А</p></p>","<ul><p>А</p></ul>","<table><tr><p>А</p></tr></table>",
            "<table><tr><td><table><tr><td>А</td></tr></table></td></tr></table>")) {
            assertTrue(richBlocks(invalid).isEmpty(),invalid)
        }
    }

    @Test fun paragraphBoundariesSurviveFormattingUntilExplicitlyDeleted() {
        val source="<p>А</p><p>Б</p>"
        val doc=richDocument(source)
        val bold=doc.decorate(0,doc.text.length,Decoration.Bold)
        assertEquals("<p><strong>А</strong></p><p><strong>Б</strong></p>",bold.html())
        assertEquals(source,bold.decorate(0,doc.text.length,Decoration.Bold).html())
        assertEquals("<p>АБ</p>",doc.change("АБ").html())
        assertEquals("<p></p><p>Б</p>",doc.change("\nБ").html())
        assertEquals("<p></p><p></p>",richDocument("<p></p><p></p>").html())
        assertEquals("<p>А<br>Б</p>",richDocument("А\nБ").html())
    }

    @Test fun changingOneCellPreservesOtherMarkupAndLinks() {
        val token=formulaAtom("dice","2d6 + 1","Кость",null).html()
        val table="<table><thead><tr><th>Название</th><th>Бросок</th></tr></thead>"+
            "<tbody><tr><td>А</td><td>$token</td></tr></tbody></table>"
        val before="<p class='custom'>Сохранить</p>"
        val after="<p><a href='/handbook/item/44'>Описание</a></p>"
        val source=before+table+after
        val parts=richBlocks(source)
        assertEquals(2,parts.size)
        val grid=parts.first().block
        assertTrue(grid.table && grid.heading)
        assertEquals(token,grid.rows[1][1])
        val label=richDocument("Б").change("Б <текст>").html().removeSurrounding("<p>","</p>")
        val next=changeBlock(source,parts.first(),grid.withCell(1,0,label))
        assertEquals(before+table.replace("<td>А</td>","<td>Б &lt;текст&gt;</td>")+after,next)
        assertEquals(before+after,changeBlock(source,parts.first(),null))
        assertFailsWith<IllegalArgumentException> { changeBlock("<p>Другое</p>"+source,parts.first(),grid) }
    }

    @Test fun rearrangeListAndExtendTableWithNoRaggedRows() {
        val source="<ol><li><strong>А</strong></li><li>Б</li></ol>"
        val list=richBlocks(source).single().block
        val edit=list.moveRow(0,1).insertRow(2).withCell(2,0,"В").copy(tag="ul")
        assertEquals("<ul><li>Б</li><li><strong>А</strong></li><li>В</li></ul>",edit.html())
        val table=RichBlock("table",listOf(listOf("Ключ","Цена"),listOf("А","2")),true)
        val larger=table.insertColumn(1).insertRow(2).withCell(2,1,"Новая")
        assertTrue(larger.rows.all { it.size==3 })
        assertEquals(larger,richBlocks(larger.html()).single().block)
        assertEquals(table,larger.dropColumn(1).dropRow(2))
        assertFailsWith<IllegalArgumentException> { table.moveRow(1,0) }
        assertFalse(table.dropRow(0).heading)
    }

    @Test fun protectsUnknownOrAmbiguousLayouts() {
        for (html in listOf(
            "<table><tr><td colspan='101'>A</td></tr></table>",
            "<table><tr><td rowspan='2'>A</td></tr></table>",
            "<table><tr><td colspan='2' onclick='x'>A</td></tr></table>",
            "<table><tr><td colspan='2' colspan='1'>A</td></tr></table>",
            "<table><tr><td colspan='17'>A</td></tr></table>",
            "<table><tr><td>A</td><td rowspan='2'>B</td></tr><tr><td colspan='2'>C</td></tr></table>",
            "<ul><li>А<ul><li>Б</li></ul>В</li></ul>",
            "<table><tr><td>A</td></tr><tr><td>B</td><td>C</td></tr></table>",
            "<ul><li>незакрыто</ul>",
            "<ul><br><li>Лишний перенос</li></ul>",
            "<table><tr><br><td>А</td></tr></table>",
            "<table><thead><tr><td>А</td></tr></thead></table>",
            "<table><thead><tr><th>А</th></tr><tr><td>Б</td></tr></thead></table>",
            "<table><tbody><tr><td>А</td></tr></tbody><tbody><tr><td>Б</td></tr></tbody></table>",
            "<script><p>Закрыто</p></script>",
            "<blockquote><h3>Текст</h3></blockquote>",
        )) {
            assertTrue(richBlocks(html).isEmpty(),html)
            val block=RichBlock("h2",listOf(listOf("Сцена")))
            assertEquals(html+"<h2>Сцена</h2>",changeBlock(html,null,block))
        }
    }

    @Test fun spanGeometryIsRoundTrippableAndSingleCellEditsAreSurgical() {
        val token=formulaAtom("dice","d20+4","Проверка",null).html()
        val source="<p>До</p><table>\n<tr><td rowspan='2'>А</td><td colspan=\"2\">$token</td></tr>"+
            "<tr><td>Б</td><td>В</td></tr>\n</table><p>После</p>"
        val part=richBlocks(source)[1]
        val grid=part.block
        assertEquals(3,grid.columns)
        assertEquals(4,grid.anchors().size)
        assertEquals(RichSpan(0,0,1,2),grid.spanAt(1,0))
        assertEquals(RichSpan(0,1,2,1),grid.spanAt(0,2))
        assertEquals(source.replace("<td>В","<td>Г"),changeBlock(source,part,grid.withCell(1,2,"Г")))
        assertEquals(grid,richBlocks(grid.html()).single().block)
        assertFailsWith<IllegalArgumentException> { grid.withCell(1,0,"Скрыто") }
        assertFailsWith<IllegalArgumentException> { grid.dropRow(0) }
        assertNull(grid.mergeCell(0,0,false))
    }

    @Test fun mergeSplitAndHeadingKeepBothValuesAndDoNotCrossSections() {
        val grid=RichBlock("table",listOf(listOf("А","Б"),listOf("В","<b>Г</b>"),listOf("Д","Е")),true)
        assertNull(grid.mergeCell(0,1,true))
        val one=assertNotNull(grid.mergeCell(1,0,false))
        val two=assertNotNull(one.mergeCell(2,0,false))
        val four=assertNotNull(two.mergeCell(1,0,true))
        assertEquals(3,four.anchors().size)
        assertEquals("В<br><b>Г</b><br>Д<br>Е",four.rows[1][0])
        assertEquals(four,richBlocks(four.html()).single().block)
        val split=four.splitCell(2,1)
        assertEquals(6,split.anchors().size)
        assertEquals(four.rows[1][0],split.rows[1][0])
        assertFalse(split.structured)
        assertEquals(split,richBlocks(split.html()).single().block)
    }

    @Test fun mixedListsKeepParentsNumbersAndWhitespace() {
        val source="<ol><li>Первый<ul><li>А</li><li><b>Б</b></li></ul>  </li><li>Второй</li></ol>"
        val part=richBlocks(source).single()
        val block=part.block
        assertEquals(listOf(0,1,1,0),block.levels.map { it.depth })
        assertEquals("2.",block.listLabel(3))
        assertEquals(block,richBlocks(block.html()).single().block)
        assertEquals(source.replace(">А<",">С<"),changeBlock(source,part,block.withCell(1,0,"С")))
        assertNull(block.indented(1,false))
        val shifted=assertNotNull(block.indented(2,false))
        assertEquals(0,shifted.level(2).depth)
        val root=assertNotNull(shifted.indented(1,false))
        assertFalse(root.structured)
        assertEquals(root,richBlocks(root.html()).single().block)
        assertEquals(1,assertNotNull(root.indented(1,true)).level(1).depth)
    }

    @Test fun rectangularLayoutsAndMixedIndentationSurviveEditing() {
        val grid=RichBlock("table",List(4) { y -> List(5) { x -> "[$y,$x]" } })
        var edited=grid
        for (y in grid.rows.indices) repeat(4) {
            edited=assertNotNull(edited.mergeCell(y,0,false))
            assertEquals(edited,richBlocks(edited.html()).single().block)
        }
        repeat(3) { edited=assertNotNull(edited.mergeCell(0,0,true)) }
        assertEquals(1,edited.anchors().size)
        assertEquals(edited,richBlocks(edited.html()).single().block)
        assertEquals(grid.rows.flatten().joinToString("<br>"),edited.rows.first().first())
        val split=edited.splitCell(3,4)
        assertEquals(20,split.anchors().size)
        assertEquals(split,richBlocks(split.html()).single().block)
        val mixed="<ol><li>А<ul><li>Б<ol><li>В</li></ol></li></ul></li><li>Г</li></ol>"
        val list=richBlocks(mixed).single().block
        for (i in list.rows.indices) for (more in listOf(false,true)) {
            val variant=list.indented(i,more) ?: continue
            assertEquals(variant,richBlocks(variant.html()).single().block)
        }
    }
}
