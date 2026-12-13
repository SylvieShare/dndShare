package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import kotlin.test.*

class ProjectionTest {
    @Test fun projectedCentersReturnToGridAtEveryAngle() {
        for (yaw in -90..360 step 15) for (pitch in listOf(18f, 35f, 45f, 85f, 90f)) {
            val camera = MapCamera(64, 32, 390f, 580f, 2.5f, -23.8f, 12.3f, yaw.toFloat(), pitch)
            for (p in listOf(GridCell(0,0), GridCell(63,31), GridCell(35,12))) {
                val point = camera.project(p.x + .5f, p.y + .5f, 2.75f)
                assertEquals(p, camera.cell(point.x, point.y, 2.75f))
            }
        }
    }

    private val floor = TileModel("floor", "Пол", "floor", 1, 1)
    private val models = mapOf("floor" to floor)
    private val scene = Json.parseToJsonElement("""
        {"kind":"tiles","width":5,"height":3,
         "tiles":[{"id":"a","x":0,"y":0,"modelId":"floor"},{"id":"b","x":1,"y":0,"modelId":"floor"},
                  {"id":"c","x":2,"y":0,"modelId":"floor"},{"id":"d","x":3,"y":0,"modelId":"floor"}],
         "zones":[{"id":"hall","cells":[0,1,2],"rects":[{"x":3.5,"y":0,"width":1,"height":1}]}],
         "areas":[{"name":"secret","id":"r","fog":true,"tileIds":["b"],"objectIds":["locked"]}],
         "objects":[{"id":"door","x":0.5,"y":0.5,"open":false},{"id":"locked","x":0.5,"y":0.5},
            {"id":"hidden","x":1.5,"y":0.5}],"lights":[{"name":"hint"}]}
    """).jsonObject
    private val state = Json.parseToJsonElement("""
        {"fog":true,"defaultVisibility":"hidden","zones":{"hall":"visible"},"objects":{"door":true},
         "tokens":[{"x":0.5,"y":0.5},{"x":0.5,"y":0.5,"physical":true},{"x":1.5,"y":0.5},
                   {"x":0.5,"y":0.5,"hidden":true}]}
    """).jsonObject

    @Test fun hidesAreasObjectsTokensAndPartiallyExposedTilesBeforeRendering() {
        val result = playerScene(scene, state, models)
        assertEquals(listOf(JsonPrimitive("a"),JsonPrimitive("c")), result.rows("tiles").map { it["id"] })
        assertTrue(result.rows("objects").single().flag("open"))
        assertEquals(1, result.rows("tokens").size)
        assertTrue("areas" !in result && "zones" !in result && "lights" !in result)
        assertEquals(3, playerScene(scene, buildJsonObject { put("fog", false) }, models).rows("tiles").size)
    }

    @Test fun missingVisibilityAndIncompleteCatalogueFailClosed() {
        assertTrue(playerScene(scene, state, emptyMap()).isEmpty())
        assertTrue(playerScene(scene, buildJsonObject {}, models).isEmpty())
        assertTrue(playerScene(scene, buildJsonObject { put("fog", true) }, models).rows("tiles").isEmpty())
    }
}
