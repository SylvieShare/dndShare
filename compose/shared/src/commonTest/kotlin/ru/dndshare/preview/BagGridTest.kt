package ru.dndshare.preview

import kotlin.test.*
import androidx.compose.ui.unit.*

class BagGridTest {
    @Test fun hintClampsToItsOwnWindowAndFlipsBelowTheTopRow() {
        val size=IntSize(120,54)
        assertEquals(IntOffset(0,88),bagHintPosition(IntRect(0,0,80,80),IntSize(390,915),size,8))
        assertEquals(IntOffset(270,238),bagHintPosition(IntRect(310,300,390,380),IntSize(390,915),size,8))
        assertEquals(IntOffset.Zero,bagHintPosition(IntRect(10,20,50,60),IntSize(100,50),size,8))
    }

    @Test fun activeDragKeepsSlotIndicesAcrossResizeAndClearsOnCancellation() {
        val grid=BagGridState()
        val entry=Moving("chalk",CellAddress("bag",6))
        assertEquals(4,grid.columns(358f,null))
        grid.begin(entry,4)
        assertEquals(4,grid.columns(802f,null))
        assertEquals(entry.from,grid.destination)
        grid.clear()
        assertNull(grid.destination)
        assertNull(grid.dragging)
        assertEquals(9,grid.columns(802f,null))
        grid.begin(entry,9)
        assertEquals(9,grid.columns(358f,null))
        assertEquals(4,grid.columns(358f,4))
    }
}
