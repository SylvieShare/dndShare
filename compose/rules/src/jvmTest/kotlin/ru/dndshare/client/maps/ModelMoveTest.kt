package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.*
import ru.dndshare.client.character.*

class ModelMoveTest {
    private val floor=TileModel("base","Опора","floor",1,1,canStand=true,
        supportSlots=listOf(Socket(0,0,1,1,.75f)),placementPoints=listOf(SurfacePoint(.2f,.6f,.5f)))
    private val high=TileModel("high","Колонна","wall",1,1)
    private val figure=TileModel("figure","Фишка","object",1,1)
    private val models=listOf(floor,high,figure).associateBy { it.id }
    private val base=MapDraft(buildJsonObject {
        put("document",newMapDocument(7,6));put("owned",true);put("revision",1)
    }).place(floor,models,1,2,90,mirrored=true)
        .place(floor,models,5,4,0).place(high,models,1,2,0,1)
        .placeObject("crate",1,2,45,1f,false,models,figure)
        .placeObject("barrel",3,5,45,1f,false,models)

    @Test fun moveWholeStructureWithLightAndStableLinksAsOneUndoUnit() {
        val key=base.document.tileViews(models).first().id
        val id=base.document.rows("objects").first().text("id")
        val light=buildJsonObject {
            put("id","lamp");put("x",1.4);put("y",2.8);put("elevation",.5)
            put("anchor",buildJsonObject { put("kind","object");put("id",id) })
        }
        val original=base.change(SheetPatch(path=sheetPath("document","lights"),value=JsonArray(listOf(light))))
        val move=ModelMove(original.document,models,"tiles",key)
        val result=move.apply(original,GridCell(2,-1))
        assertEquals(original.edits.size+1,result.edits.size)
        assertEquals(original.document,result.undo().document)
        val rows=result.document.tileViews(models)
        assertEquals(listOf(3,5,3),rows.map { it.x })
        assertEquals(listOf(1,4,1),rows.map { it.y })
        assertEquals(setOf(key),rows.placements().getValue(rows.last().id).supports)
        val token=result.document.rows("objects").first()
        assertEquals(id,token.text("id"))
        assertEquals(key,token["placement"].objectValue().text("tileId"))
        assertEquals(3.4f,token.decimal("x"),.001f)
        assertEquals(1.8f,token.decimal("y"),.001f)
        val lamp=result.document.rows("lights").single()
        assertEquals(3.4f,lamp.decimal("x"),.001f)
        assertEquals(1.8f,lamp.decimal("y"),.001f)
        assertEquals(original.document.rows("objects").last(),result.document.rows("objects").last())
    }

    @Test fun rejectsCollisionsBoundariesStaleSourceAndMissingPoint() {
        val rows=base.document.tileViews(models)
        val move=ModelMove(base.document,models,"tiles",rows.first().id)
        assertSame(base,move.apply(base,GridCell(0,0)))
        assertFailsWith<IllegalArgumentException> { move.patch(GridCell(4,2)) }
        assertFailsWith<IllegalArgumentException> { move.patch(GridCell(-2,1)) }
        assertFailsWith<IllegalArgumentException> { move.apply(base.grid(false),GridCell(1,1)) }
        val top=ModelMove(base.document,models,"tiles",rows.last().id)
        assertFailsWith<IllegalArgumentException> { top.patch(GridCell(2,1)) }
        val one=base.document.rows("objects").first()
        val obj=ModelMove(base.document,models,"objects",one.text("id"))
        assertFailsWith<IllegalArgumentException> { obj.patch(GridCell(3,2)) }
        val moved=obj.apply(base,GridCell(4,2)).document.rows("objects").first()
        assertEquals(rows[1].id,moved["placement"].objectValue().text("tileId"))
        assertEquals(5.2f,moved.decimal("x"),.001f)
        assertEquals(one["rotation"],moved["rotation"])
    }

    @Test fun planarMotionFollowsThePointerAtAllCameraAngles() {
        for (angle in listOf(0f,45f,115f,-25f)) for (pitch in listOf(19f,35.26439f,90f)) {
            val camera=MapCamera(14,10,410f,700f,1f,0f,0f,angle,pitch)
            val a=camera.project(5.1f,5.8f,1.8f)
            val b=camera.project(7.1f,4.8f,1.8f)
            assertEquals(GridCell(2,-1),camera.gridDelta(a.x,a.y,b.x-a.x,b.y-a.y))
            assertNull(camera.gridDelta(a.x,a.y,-700f,0f))
        }
    }

    @Test fun isometricEditorAndReducedPixelBufferKeepTheSameWorldCentre() {
        val camera=MapCamera(10,6,314f,850f,1f,0f,0f,45f,35.26439f,fitMargin=40f,sceneHeight=1.75f)
        assertEquals(24.2184f,camera.side,.001f)
        val center=camera.project(5f,3f)
        assertEquals(157f,center.x,.001f)
        assertEquals(425f,center.y,.001f)
        val frame=camera.copy(viewWidth=157f,viewHeight=425f,fitMargin=20f)
        assertEquals(camera.side,frame.side*2,.001f)
        val higher=camera.copy(viewWidth=1200f,viewHeight=300f,sceneHeight=7f)
        assertTrue(higher.side<higher.copy(sceneHeight=1f).side)
        assertEquals(GridCell(5,3),camera.cell(157f,425f))
        assertEquals(GridCell(5,3),frame.cell(78.5f,212.5f))
        assertEquals(.5f,camera.copy(viewWidth=30f).side)
    }
}
