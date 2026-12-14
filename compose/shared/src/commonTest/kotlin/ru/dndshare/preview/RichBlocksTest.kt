package ru.dndshare.preview

import kotlin.test.*

class RichBlocksTest {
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

    @Test fun protectsUnrecognizedStructuresIncludingMergedCells() {
        for (html in listOf(
            "<table><tr><td colspan='2'>A</td></tr></table>",
            "<ul><li>А<ul><li>Б</li></ul></li></ul>",
            "<table><tr><td>A</td></tr><tr><td>B</td><td>C</td></tr></table>",
            "<ul><li>незакрыто</ul>",
            "<script><p>Закрыто</p></script>",
            "<blockquote><h3>Текст</h3></blockquote>",
        )) {
            assertTrue(richBlocks(html).isEmpty(),html)
            val block=RichBlock("h2",listOf(listOf("Сцена")))
            assertEquals(html+"<h2>Сцена</h2>",changeBlock(html,null,block))
        }
    }
}
