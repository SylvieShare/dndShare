package ru.dndshare.preview

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.preview.maps.deskSelection

class DeskSelectionTest {
    @Test fun activeMapOpensOnceAndAnExplicitReturnStaysOnTheList() {
        val a=buildJsonObject {put("id","a")}
        val b=buildJsonObject {put("id","b")}
        val display=buildJsonObject {put("mapId","b");put("visible",true)}
        val rows=listOf(a,b)
        assertSame(b,deskSelection(rows,display,null))
        assertSame(a,deskSelection(rows,JsonObject(emptyMap()),null))
        assertSame(a,deskSelection(rows,display,"a"))
        assertNull(deskSelection(rows,display,""))
        assertNull(deskSelection(rows,display,"removed"))
        assertNull(deskSelection(emptyList(),display,null))
    }
}
