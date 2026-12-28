package ru.dndshare.preview

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.maps.*
import ru.dndshare.preview.maps.makeScene

class SceneElevationTest {
    @Test fun unanchoredPropsUseHighestCoveringFloorAndRespectCellEdges() {
        val tile=TileModel("tile","Плита","floor",2,1,maxHeight=2f)
        val doc=Json.parseToJsonElement("""{"kind":"tiles","width":6,"height":6,
          "tiles":[{"id":"a","x":1,"y":1,"modelId":"tile","level":0},
                   {"id":"b","x":1,"y":1,"modelId":"tile","level":1}],
          "objects":[{"id":"left","x":1,"y":1,"kind":"crate"},
                     {"id":"right","x":2.99,"y":1.99,"kind":"crate"},
                     {"id":"edge","x":3,"y":1,"kind":"crate"},
                     {"id":"below","x":1,"y":2,"kind":"crate"}]}""").jsonObject
        val scene=makeScene(doc,mapOf("tile" to tile),emptyMap(),true,null)
        val top=scene.pieces.filter { it.key=="tiles" }.maxOf { it.top }
        assertTrue(top>0)
        assertEquals(listOf(top,top,0f,0f),scene.pieces.filter { it.key=="objects" }.map { it.base })
    }
}
