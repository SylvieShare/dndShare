package ru.dndshare.preview

import kotlin.test.*
import ru.dndshare.preview.sessions.*

class WorldNavigationTest {
    @Test fun hiddenCursorStartsAtTheRequestedEdgeAndNeverWraps() {
        assertEquals(-1,worldCursor(-1,0,-1))
        assertEquals(23,worldCursor(-1,24,-1))
        assertEquals(0,worldCursor(-1,24,1))
        assertEquals(23,worldCursor(23,24,1))
        assertEquals(0,worldCursor(0,24,-1))
        assertEquals(17,worldCursor(18,24,-1))
    }

    @Test fun scrollJustEnoughToRevealTheRowAtEitherEdge() {
        assertEquals(0,worldRevealOffset(0,120,20,66))
        assertEquals(18,worldRevealOffset(0,120,92,138))
        assertEquals(-6,worldRevealOffset(-4,120,-10,36))
        assertEquals(0,worldRevealOffset(0,40,0,50))
    }
}
