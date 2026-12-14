package ru.dndshare.preview

import kotlin.test.*
import ru.dndshare.data.Track
import ru.dndshare.preview.music.trackRange

class MusicSelectionTest {
    @Test fun rangeFollowsTheFilteredOrderAndCannotSelectInvisibleRows() {
        val rows=listOf(9L,5L,2L,7L).map { Track(it,it.toString()) }
        assertEquals(setOf(5L,2L,7L),trackRange(rows,7L,5L))
        assertEquals(setOf(5L,2L,7L),trackRange(rows,5L,7L))
        assertEquals(setOf(5L),trackRange(rows,111L,5L))
        assertEquals(setOf(2L),trackRange(rows,null,2L))
        assertTrue(trackRange(rows,5L,6L).isEmpty())
    }
}
