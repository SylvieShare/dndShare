package ru.dndshare.client.session

import kotlinx.serialization.json.*
import kotlin.test.*

class BlockWidthTest {
    @Test fun gripStaysUnderPointerAtAnyZoomAndRespectsLimits() {
        for (zoom in listOf(.15f,.5f,.86f,1f,2f,3.2f)) {
            assertEquals(372,draggedBlockWidth(300,72f*zoom,zoom))
            assertEquals(220,draggedBlockWidth(300,-120f*zoom,zoom))
            assertEquals(640,draggedBlockWidth(300,600f*zoom,zoom))
            assertEquals(300,draggedBlockWidth(300,0f,zoom))
        }
        assertEquals(301,draggedBlockWidth(300,.5f,1f))
        assertFailsWith<IllegalArgumentException> { draggedBlockWidth(300,2f,0f) }
        assertFailsWith<IllegalArgumentException> { draggedBlockWidth(300,Float.NaN,1f) }
    }

    @Test fun editorAndGraphReadSameWidthForEveryType() {
        for ((key,width) in sceneBlockWidths) {
            fun row(value:String)=buildJsonObject { put("type",key);put("width",value) }
            assertEquals(width,row("").sceneBlockWidth())
            assertEquals(width,row("0").sceneBlockWidth())
            assertEquals(220,row("13").sceneBlockWidth())
            assertEquals(524,row("523.5").sceneBlockWidth())
            assertEquals(640,row("801").sceneBlockWidth())
        }
    }
}
