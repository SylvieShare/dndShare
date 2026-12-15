package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.*
import ru.dndshare.client.character.*

class ModelSelectionTest {
    private val floor=TileModel("base","Опора","floor",1,1,canStand=true,
        supportSlots=listOf(Socket(0,0,1,1,.75f)),placementPoints=listOf(SurfacePoint(.2f,.6f,.5f)))
    private val high=TileModel("high","Колонна","wall",1,1)
    private val figure=TileModel("figure","Фишка","object",1,1)
    private val models=listOf(floor,high,figure).associateBy { it.id }
    private val base=MapDraft(buildJsonObject {
        put("document",newMapDocument(7,6));put("owned",true);put("revision",1)
    }).place(floor,models,1,2,90,mirrored=true)
        .place(floor,models,2,2,0).place(high,models,1,2,0,1)
        .placeObject("crate",1,2,45,1f,false,models,figure)
        .placeObject("barrel",3,5,45,1f,false,models)
        .area("Зал",false,false,"#ffffff").area("Крыша",false,false,"#444444")
    private val keys=base.document.tileViews(models).map { it.id }
    private val objects=base.document.rows("objects").map { it.text("id") }
    private val areas=base.document.rows("areas").map { it.text("id") }
    private val two=ModelSelection(keys.take(2).toSet())
    private val selected=two.toggle("objects",objects[0])
    private fun decorated():MapDraft {
        val decal=Decal.create(builtinDecals.first(),DecalHit(DecalAnchor("object",objects[0]),
            Vertex(0f,.5f,0f),Vertex(0f,1f,0f)))
        val d=base.change(base.document.saveDecal(decal))
        val light=buildJsonObject {
            put("id","lamp");put("x",1.4);put("y",2.8);put("elevation",.5);put("builtinKey","inside")
            put("anchor",buildJsonObject { put("kind","object");put("id",objects[0]) })
        }
        val loose=JsonObject(light-"builtinKey"-"anchor"+("id" to JsonPrimitive("loose")))
        return d.change(SheetPatch(path=sheetPath("document","lights"),value=JsonArray(listOf(light,loose))))
    }

    @Test fun moveAreaMembershipIsAtomicAndNeverDuplicated() {
        val first=base.assign(areas[0],"tiles",keys[0]).assign(areas[0],"objects",objects[0])
        val next=first.groupArea(selected,areas[1])
        assertEquals(first.document,next.undo().document)
        assertSame(next,next.groupArea(selected,areas[1]))
        val (old,roof)=next.document.rows("areas")
        assertTrue(old["tileIds"].arrayValue().isEmpty() && old["objectIds"].arrayValue().isEmpty())
        assertEquals(two.tiles.map(::JsonPrimitive),roof["tileIds"].arrayValue().toList())
        assertEquals(listOf(JsonPrimitive(objects[0])),roof["objectIds"].arrayValue().toList())
        assertEquals(base.document,next.groupArea(selected).document)
        val third=next.groupArea(selected,create="Восток")
        assertEquals(3,third.document.rows("areas").size)
        assertEquals(next.document,third.undo().document)
        assertFailsWith<IllegalArgumentException> { first.groupArea(selected,"gone") }
        val hidden=first.area("Зал",true,false,"#ffffff",areas[0])
        assertEquals(setOf(keys[1]),selected.visible(hidden.document).tiles)
        assertFailsWith<IllegalArgumentException> { hidden.groupArea(selected,areas[1]) }
    }

    @Test fun removalRequiresConfirmationOnSameSnapshotAndCleansDependents() {
        val first=decorated().groupArea(selected,areas[1])
        val confirm=GroupRemoval(first.document,ModelSelection(setOf(keys[0])),models)
        assertEquals(2,confirm.extra)
        assertEquals(1,confirm.lights)
        assertEquals(1,confirm.decals)
        assertFailsWith<IllegalArgumentException> { confirm.apply(first.grid(false)) }
        val next=confirm.apply(first)
        assertEquals(first.document,next.undo().document)
        assertEquals(keys[1],next.document.rows("tiles").single().text("id"))
        assertEquals(objects[1],next.document.rows("objects").single().text("id"))
        assertEquals("loose",next.document.rows("lights").single().text("id"))
        assertTrue("decals" !in next.document)
        assertTrue(next.document.rows("areas")[1]["objectIds"].arrayValue().isEmpty())
        assertEquals(JsonPrimitive(keys[1]),next.document.rows("areas")[1]["tileIds"].arrayValue().single())
    }

    @Test fun copyingPreservesLocalCoordinatesAndRebindsVisualChildren() {
        val first=decorated()
        val buffer=ModelCopy(first.document,ModelSelection(keys.toSet()),models)
        assertEquals(4,buffer.count)
        val (next,chosen)=buffer.paste(first,GridCell(4,1))
        assertEquals(4,chosen.size)
        assertTrue(chosen.tiles.intersect(keys.toSet()).isEmpty())
        assertEquals(first.document,next.undo().document)
        val clone=next.document.rows("objects").last()
        assertTrue(clone.text("uid").isBlank())
        assertEquals(chosen.objects.single(),clone.text("id"))
        assertTrue(clone["placement"].objectValue().text("tileId") in chosen.tiles)
        assertEquals(4.4f,clone.decimal("x"),.001f)
        assertEquals(1.8f,clone.decimal("y"),.001f)
        assertEquals(2,next.document.rows("decals").size)
        assertEquals(3,next.document.rows("lights").size)
        for (key in listOf("lights","decals")) {
            val rows=next.document.rows(key)
            assertNotEquals(rows.first().text("id"),rows.last().text("id"))
            assertTrue(chosen.owns(rows.last()))
            assertFalse(chosen.owns(rows.first()))
        }
        assertEquals(4.4f,next.document.rows("lights").last().decimal("x"),.001f)
        assertFailsWith<IllegalArgumentException> { buffer.paste(first,GridCell(2,2)) }
        assertFailsWith<IllegalArgumentException> { buffer.paste(first,GridCell(6,5)) }
        assertFailsWith<IllegalArgumentException> { buffer.paste(next,GridCell(5,2)) }
    }

    @Test fun groupMovementIncludesUnselectedUpperLevelAndOneAnchorOnlyOnce() {
        val before=decorated()
        val move=ModelMove(before.document,models,"tiles",keys[1],two)
        assertEquals(GridCell(2,1),move.span)
        val next=move.apply(before,GridCell(1,0))
        assertEquals(listOf(2,3,2),next.document.tileViews(models).map { it.x })
        assertEquals(2.4f,next.document.rows("objects").first().decimal("x"),.001f)
        assertEquals(2.4f,next.document.rows("lights").first().decimal("x"),.001f)
        assertEquals(before.document,next.undo().document)
        assertFailsWith<IllegalArgumentException> { move.apply(before,GridCell(5,1)) }
    }
}
