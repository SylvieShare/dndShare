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
        val result = playerMap(scene, state, models).scene
        assertEquals(listOf(JsonPrimitive("a"),JsonPrimitive("c")), result.rows("tiles").map { it["id"] })
        assertTrue(result.rows("objects").single().flag("open"))
        assertEquals(1, result.rows("tokens").size)
        assertTrue("areas" !in result && "zones" !in result && "lights" !in result)
        assertEquals(3, playerMap(scene, buildJsonObject { put("fog", false) }, models).scene.rows("tiles").size)
    }

    @Test fun partialLargeTilesRevealOnlyAnonymousClippedGround() {
        val doc = Json.parseToJsonElement("""
            {"kind":"tiles","width":5,"height":3,
             "tiles":[{"id":"private","modelId":"stairs","x":0,"y":0,"rotation":90}],
             "objects":[{"id":"chest","x":0.5,"y":0.5,"placement":{"tileId":"private"}}],
             "decals":[{"anchor":{"id":"private","kind":"tile"},"imageUrl":"secret"}],
             "zones":[{"id":"hall","cells":[0],"rects":[{"x":1.5,"y":0,"width":1,"height":1}]}]}
        """).jsonObject
        val source = models+("stairs" to floor.copy(id="stairs",width=1,height=4))
        val player = playerMap(doc,state,source)
        val shown = player.ground
        assertEquals(listOf(GroundRun(0,8,0,false,8),GroundRun(12,20,0,false,8)),shown)
        assertTrue(shown.all { it.row<8 })
        for (key in listOf("private","stairs","secret","chest")) assertFalse(key in player.scene.toString())
        val hidden = JsonObject(doc + ("areas" to Json.parseToJsonElement(
            """[{"hidden":true,"tileIds":["private"]}]""")))
        assertTrue(playerMap(hidden,state,source).ground.isEmpty())
        val explored = JsonObject(state + ("zones" to Json.parseToJsonElement("""{"hall":"explored"}""")))
        assertTrue(playerMap(doc,explored,source).ground.all { it.explored })
        val clear = playerMap(doc,buildJsonObject { put("fog",false) },source)
        assertTrue(clear.ground.isEmpty())
        assertEquals(1,clear.scene.rows("tiles").size)
    }

    @Test fun repeatedIdentifiersCannotReleaseHiddenTiles() {
        val repeated = JsonObject(scene+("tiles" to JsonArray(List(2) { scene.rows("tiles").first() })))
        assertTrue(playerMap(repeated,state,models).scene.isEmpty())
    }

    @Test fun missingVisibilityAndIncompleteCatalogueFailClosed() {
        assertTrue(playerMap(scene, state, emptyMap()).scene.isEmpty())
        assertTrue(playerMap(scene, buildJsonObject {}, models).scene.isEmpty())
        assertTrue(playerMap(scene, buildJsonObject { put("fog", true) }, models).scene.rows("tiles").isEmpty())
    }

    @Test fun explorationShowsGroundButNeverReenablesMarkersOrHiddenObjects() {
        val explored = JsonObject(state + ("zones" to JsonObject(mapOf("hall" to JsonPrimitive("explored")))))
        val projected = playerMap(scene,explored,models)
        val grid = requireNotNull(projected.mask)
        assertEquals(Sight.Explored,grid.sight(.5f,.5f))
        assertEquals(Sight.Hidden,grid.sight(1.5f,.5f))
        assertEquals(Sight.Hidden,grid.minimum(3,0))
        assertEquals(Sight.Explored,grid.sight(3.75f,.5f))
        assertEquals(2,projected.scene.rows("tiles").size)
        assertTrue(projected.scene.rows("tokens").isEmpty())
        assertTrue(projected.scene.rows("objects").isEmpty())
    }

    @Test fun denseOverlappingZonesProduceTheSameMaskAsSingleCoverage() {
        val dense = JsonObject(scene + ("zones" to JsonArray(List(48) { scene.rows("zones").single() })))
        val actual = BattleFog.from(dense,state)!!.grid
        val expected = BattleFog.from(scene,state)!!.grid
        for (x in 0 until 40) for (y in 0 until 24)
            assertEquals(expected.sight(x/8f,y/8f),actual.sight(x/8f,y/8f))
    }

    @Test fun depthBufferUsesWorldCoordinatesForFogOnHorizontalAndVerticalSurfaces() {
        val fog = BattleFog.from(scene,state)!!.grid
        val camera = MapCamera(5,3,200f,120f,1f,0f,0f,0f,90f)
        for (master in listOf(true,false)) for (ground in listOf(true,false)) {
            val frame = DepthFrame(200,120)
            val a = camera.project(0f,0f)
            val b = camera.project(5f,0f)
            val c = camera.project(5f,3f)
            val d = camera.project(0f,3f)
            frame.triangle(a,b,c,-1,1,ground)
            frame.triangle(a,c,d,-1,1,ground)
            frame.finish(camera,false,fog=fog,public=!master)
            fun index(x: Float): Int {
                val point = camera.project(x,.5f)
                return point.x.toInt()+200*point.y.toInt()
            }
            assertEquals(-1,frame.colors[index(.5f)])
            assertEquals(-1,frame.colors[index(3.75f)])
            val hidden = frame.colors[index(3.25f)]
            if (master) assertTrue((hidden and 255) in 60..90)
            else {
                assertEquals(0,hidden)
                val point = index(3.25f)
                assertNull(frame.owner(point%200,point/200))
            }
        }
    }
}
