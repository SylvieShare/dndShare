package ru.dndshare.preview

import kotlin.test.*

class FeedPositionTest {
    private val before=(200L downTo 1L).toList()

    @Test fun followsTopAndKeepsLargeInsertionsAnchoredInEitherDirection() {
        val after=(330L downTo 131L).toList()
        assertEquals(FeedPosition(0,0),feedPosition(before,after,0,0))
        assertEquals(FeedPosition(130,20),feedPosition(before,after,0,20))
        assertEquals(FeedPosition(166,12),feedPosition(before,after,36,12))
        assertEquals(FeedPosition(36,12),feedPosition(after,before,166,12))
        assertNull(feedPosition(before,before,5,21))
    }

    @Test fun journalHeadersAreIndependentOfEntryKeys() {
        val after=(350L downTo 1L).toList()
        assertNull(feedPosition(before,after,1,25,2))
        assertEquals(FeedPosition(159,12),feedPosition(before,after,9,12,2))
        assertNull(feedPosition(before,before+listOf(-1L),3,10))
    }

    @Test fun evictionSelectsTheNearestSurvivorOrTheBeginning() {
        assertEquals(FeedPosition(199,0,true),feedPosition(before,(350L downTo 151L).toList(),90,2))
        assertEquals(FeedPosition(0,0,true),feedPosition(before,(500L downTo 301L).toList(),90,2))
        assertEquals(FeedPosition(3,0,true),feedPosition(before,before-197L,3,44))
    }
}
