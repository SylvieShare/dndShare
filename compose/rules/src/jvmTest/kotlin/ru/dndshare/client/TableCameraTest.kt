package ru.dndshare.client

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.maps.*

class TableCameraTest {
    @Test fun rotatedFramesFitAndFixedCellsTrackTheMastersCenter() {
        for (rotation in listOf(0,90,180,270)) {
            val table=TableCamera(rotation=rotation,x=4f,y=3f)
            assertEquals(table,TableCamera.read(table.json(),12,6))
            val fit=table.frame(12,6,800f,440f,2f)
            assertEquals(if(rotation%180==0)60f else 30f,fit.cell,.001f)
            assertEquals(6f,fit.x)
            val fixed=table.copy(fit=false,cellPixels=64f).frame(12,6,800f,440f,2f)
            val camera=MapCamera(12,6,800f,440f,1f,0f,0f,0f,90f,table=fixed)
            val center=camera.project(4f,3f)
            assertEquals(400f,center.x,.001f)
            assertEquals(220f,center.y,.001f)
            val east=camera.project(5f,3f)
            assertEquals(listOf(528f,400f,272f,400f)[rotation/90],east.x,.001f)
            assertEquals(listOf(220f,348f,220f,92f)[rotation/90],east.y,.001f)
            val marker=camera.project(4.5f,3.5f)
            assertEquals(GridCell(4,3),camera.cell(marker.x,marker.y))
        }
    }

    @Test fun movementKeepsTheCatalogueButNewModelsAndCreatureBasesRefreshIt() {
        fun scope(x:Int=2,model:String="arch",item:Int=17,bases:Boolean=true,base:String="round",dead:Boolean=false)=
            tableModelScope(Json.parseToJsonElement("""{"tiles":[{"x":$x,"modelId":"$model"}]}""").jsonObject,
                Json.parseToJsonElement("""{"useCreatureBases":$bases,"tokens":[{"kind":"creature","x":$x,
                    "itemId":$item,"dead":$dead,"baseModelId":"$base","size":2}]}""").jsonObject)
        assertEquals(scope(),scope(x=7))
        assertNotEquals(scope(),scope(item=18))
        assertNotEquals(scope(),scope(model="steps"))
        assertNotEquals(scope(),scope(dead=true))
        assertNotEquals(scope(),scope(base="square"))
        assertEquals(scope(bases=false),scope(bases=false,base="square"))
    }

    @Test fun cataloguePreviewExcludesHiddenSurfacesPropsAndTheirDecals() {
        val document=Json.parseToJsonElement("""{"tiles":[{"id":"keep"},{"id":"dark"}],
          "areas":[{"id":"a","hidden":true,"tileIds":["dark"]},{"id":"b","fog":true,"objectIds":["fog"]}],
          "objects":[{"id":"fog"},{"id":"onDark","placement":{"tileId":"dark"}},{"id":"table"}],
          "lights":[{"id":"lamp","areaId":"a"},{"id":"torch"}],"tokens":[{"id":"npc"}],
          "decals":[{"anchor":{"id":"onDark","kind":"object"}},{"anchor":{"id":"dark","kind":"tile"}},
             {"anchor":{"id":"table","kind":"object"}}]}""").jsonObject
        val safe=snapshotDocument(document)
        assertEquals(JsonPrimitive("keep"),safe.rows("tiles").single()["id"])
        assertEquals(JsonPrimitive("table"),safe.rows("objects").single()["id"])
        assertEquals(JsonPrimitive("torch"),safe.rows("lights").single()["id"])
        assertEquals(JsonPrimitive("table"),safe.rows("decals").single().getValue("anchor").jsonObject["id"])
        assertTrue(safe.rows("tokens").isEmpty())
        assertEquals(3,document.rows("objects").size)
    }

    @Test fun calibrationAndMalformedFrames() {
        val camera=TableCamera.read(JsonObject(emptyMap()),10,4)
        assertTrue(camera.fit)
        assertEquals(5f,camera.x)
        assertEquals(2f,camera.y)
        assertEquals(60f,camera.calibrated(25f,20f).cellPixels)
        assertEquals(400f,camera.calibrated(100f,5f).cellPixels)
        assertEquals(8f,camera.calibrated(10f,200f).cellPixels)
        assertFailsWith<IllegalArgumentException>{camera.calibrated(25f,0f)}
        val invalid=TableCamera.read(Json.parseToJsonElement("""{"rotation":45,"x":999,"cellPixels":-3}""").jsonObject,8,8)
        assertEquals(0,invalid.rotation)
        assertEquals(320f,invalid.x)
        assertEquals(8f,invalid.cellPixels)
    }
}
