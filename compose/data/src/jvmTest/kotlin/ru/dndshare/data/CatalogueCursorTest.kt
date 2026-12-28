package ru.dndshare.data

import kotlin.test.*
import ru.dndshare.client.model.CatalogueItem

class CatalogueCursorTest {
    private fun batch(vararg ids:Long)=ids.map { CatalogueItem(it,5,"Запись $it") }

    @Test fun exclusionsDoNotShiftTheNextPageOrStopBeforeAnEligibleRecord() {
        val cursor=CatalogueCursor()
        assertTrue(cursor.consume(batch(1,2),2) { false }.isEmpty())
        assertEquals(2,cursor.offset)
        assertTrue(cursor.more)
        assertEquals(listOf(3L),cursor.consume(batch(2,3),2) { true }.map { it.id })
        assertEquals(4,cursor.offset)
        assertEquals(listOf(4L),cursor.consume(batch(4),2) { true }.map { it.id })
        assertFalse(cursor.more)
    }

    @Test fun repeatedPagesTerminateAndFailedSelectionCanRetry() {
        val cursor=CatalogueCursor()
        val rows=batch(1,2,2)
        assertFailsWith<IllegalStateException> { cursor.consume(rows,3) { error("interrupted") } }
        assertEquals(0,cursor.offset)
        assertEquals(2,cursor.consume(rows,3) { true }.size)
        assertTrue(cursor.more)
        assertTrue(cursor.consume(rows,3) { true }.isEmpty())
        assertFalse(cursor.more)
    }
}
