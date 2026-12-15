package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class GroupTransformTest {
    private val floor=TileModel("base","Опора","floor",2,1,canStand=true,
        supportSlots=listOf(Socket(0,0,2,1,.75f)),placementPoints=listOf(SurfacePoint(.2f,.6f,.5f)))
    private val roof=TileModel("roof","Верх","wall",1,1)
    private val figure=TileModel("figure","Фишка","object",1,1)
    private val models=listOf(floor,roof,figure).associateBy { it.id }
    private val blank=MapDraft(buildJsonObject {
        put("document",newMapDocument(7,6));put("owned",true);put("revision",1)
    })
    private val board=blank.place(floor,models,2,2,0).place(roof,models,2,2,0,1)
        .placeObject("crate",2,2,45,1f,false,models,figure)
    private val ground=board.document.tileViews(models).first().id
    private val selected=ModelSelection(setOf(ground))

    @Test fun transformNeverDragsHiddenLevelsOrProps() {
        val roof=board.document.tileViews(models).last().id
        val prop=board.document.rows("objects").single().text("id")
        for (child in listOf(ModelSelection(setOf(roof)),ModelSelection(objects=setOf(prop)))) {
            val assigned=board.groupArea(child,create="Секрет")
            val id=assigned.document.rows("areas").single().text("id")
            val hidden=assigned.area("Секрет",true,false,"#ffffff",id)
            assertEquals(selected,selected.visible(hidden.document))
            for (mirror in listOf(false,true)) assertFailsWith<IllegalArgumentException> {
                GroupTransform().apply(hidden,selected,models,mirror)
            }
        }
    }

    @Test fun fourTurnsKeepTheFirstPivotAndAllAnchors() {
        val op=GroupTransform()
        var unit=board
        repeat(4) {
            unit=op.apply(unit,selected,models,false)
            val levels=unit.document.tileViews(models)
            assertEquals(setOf(ground),levels.placements().getValue(levels.last().id).supports)
            val owner=unit.document.rows("objects").single()
            assertEquals(ground,owner["placement"].objectValue().text("tileId"))
            val point=levels.first().surface(0,0f)
            assertEquals(point.x,owner.decimal("x"),.001f)
            assertEquals(point.y,owner.decimal("y"),.001f)
        }
        assertEquals(board.document,unit.document)
        assertEquals(4,unit.edits.size-board.edits.size)
    }

    @Test fun mirrorTwiceAndTurnLightAroundItsOwner() {
        val lamp=buildJsonObject {
            put("id","glow");put("x",3.25);put("y",2.5);put("elevation",1.0)
            put("anchor",buildJsonObject { put("kind","tile");put("id",ground) })
        }
        val original=board.change(SheetPatch(path=sheetPath("document","lights"),value=JsonArray(listOf(lamp))))
        val op=GroupTransform()
        val flip=op.apply(original,selected,models,true)
        assertTrue(flip.document.tileViews(models).first().mirrored)
        assertEquals(2.75f,flip.document.rows("lights").single().decimal("x"))
        assertEquals(45,flip.document.rows("objects").first()["rotation"].number())
        assertEquals(original.document,flip.undo().document)
        assertEquals(original.document,op.apply(flip,selected,models,true).document)
        val turn=op.apply(original,selected,models,false)
        val tile=turn.document.tileViews(models).first()
        val light=turn.document.rows("lights").single()
        assertEquals(tile.x+.5f,light.decimal("x"))
        assertEquals(tile.y+1.25f,light.decimal("y"))
        assertEquals(135,turn.document.rows("objects").single()["rotation"].number())
    }

    @Test fun refuseOverlapAndUnsupportedLevelsWithoutPartialUpdates() {
        val op=GroupTransform()
        val corner=blank.place(floor,models,0,5,0)
        val choose=ModelSelection(setOf(corner.document.tileViews(models).first().id))
        assertFailsWith<IllegalArgumentException>{op.apply(corner,choose,models,false)}
        val conflict=blank.place(floor,models,2,2,0).place(floor,models,2,3,0)
        val id=conflict.document.tileViews(models).first().id
        assertFailsWith<IllegalArgumentException>{op.apply(conflict,ModelSelection(setOf(id)),models,false)}
        val missing=ModelSelection(setOf("removed"))
        assertFailsWith<IllegalArgumentException>{op.apply(board,missing,models,true)}
        assertEquals(3,board.edits.size)
    }

    @Test fun selectedObjectTurnsInPlaceWithoutItsFloor() {
        val obj=board.document.rows("objects").single()
        val selection=ModelSelection(objects=setOf(obj.text("id")))
        val next=GroupTransform().apply(board,selection,models,false)
        assertEquals(board.document["tiles"],next.document["tiles"])
        assertEquals(135,next.document.rows("objects").single()["rotation"].number())
        assertEquals(obj["placement"],next.document.rows("objects").single()["placement"])
        assertFailsWith<IllegalArgumentException> {GroupTransform().apply(board,selection,models,true)}
    }
}
