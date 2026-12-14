package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*

class DecalTest {
    private val anchor=DecalAnchor("tile","floor")
    private val up=Vertex(0f,1f,0f)
    private val hit=DecalHit(anchor,Vertex(.5f,0f,.5f),up)
    private val image=builtinDecals.first { it.name=="Руна" }
    private val decal=Decal.create(image,hit)
    private val basis=OwnerFrame { it }
    private val white=TexturePixels(1,1,intArrayOf(-1))

    @Test fun orientedOwnerAndProjectionMatchAfterReflectionAndScale() {
        val frame=OwnerFrame { v -> Vertex(8f+2*v.z,1f+2*v.y,4f+2*v.x) }
        val point=frame.world(hit.position)
        assertEquals(hit.position,frame.local(point))
        assertEquals(up,frame.localNormal(frame.vector(up)))
        val texture=TexturePixels(2,2,intArrayOf(0xffff0000.toInt(),0xff00ff00.toInt(),0xff0000ff.toInt(),0))
        val layer=DecalLayer(0,frame,decal,texture)
        fun sample(x:Float,z:Float):Int {
            val p=frame.world(Vertex(x,0f,z))
            return layer.sample(p.x,p.y,p.z,up,1f)
        }
        assertEquals(0xffff0000.toInt(),sample(.1f,.1f))
        assertEquals(0xff00ff00.toInt(),sample(.9f,.1f))
        assertEquals(0xff0000ff.toInt(),sample(.1f,.9f))
        assertEquals(0,sample(.9f,.9f))
        assertEquals(0,sample(1.02f,.1f))
    }

    @Test fun rejectsBackFacesAndUsesTheSurfaceAsTheRearDepthReference() {
        val layer=DecalLayer(0,basis,decal.copy(color="#ff0000",opacity=.5f),white)
        assertEquals(0x80ff0000.toInt(),layer.sample(.5f,.7f,.5f,up,1f))
        assertEquals(0,layer.sample(.5f,-.2f,.5f,up,1f))
        assertEquals(0,layer.sample(.5f,0f,.5f,Vertex(0f,-1f,0f),1f))
        assertEquals(0,layer.sample(.5f,0f,.5f,Vertex(1f,0f,0f),1f))
        assertEquals(decal,Decal.read(decal.json()))
        assertFailsWith<IllegalArgumentException> { decal.copy(imageUrl="https://example.invalid/custom.png") }
        assertFailsWith<IllegalArgumentException> { decal.copy(hit=hit.copy(normal=Vertex(0f,0f,0f))) }
        assertNull(decalImage(buildJsonObject { put("imageUrl","/api/items");put("pixelWidth",1);put("pixelHeight",1) }))
    }

    @Test fun visibleFragmentControlsPickingWithoutMovingOrExposingHiddenGeometry() {
        val frame=DepthFrame(32,32,true)
        val camera=MapCamera(1,1,32f,32f,1f,0f,0f,0f,90f)
        val a=Vertex(0f,0f,0f)
        val b=Vertex(32f,0f,0f)
        val c=Vertex(0f,32f,0f)
        frame.triangle(a,b,c,0xff121212.toInt(),0,true,face=0)
        frame.triangle(Vertex(0f,0f,1f),Vertex(14f,0f,1f),Vertex(0f,14f,1f),0xff0000ff.toInt(),1,true,face=1)
        val layers=listOf(DecalLayer(7,basis,decal.copy(color="#ff0000"),white))
        frame.applyDecals(camera,mapOf(0 to PaintedOwner(layers,listOf(up),up)))
        assertEquals(0xff0000ff.toInt(),frame.colors[4*32+4])
        assertNull(frame.decalAt(4,4))
        assertEquals(7,frame.decalAt(12,12))
        assertEquals(0,frame.owner(12,12))
        assertEquals(0xffff0000.toInt(),frame.colors[12*32+12])
        val fog=BattleFog.from(newMapDocument(2,2),buildJsonObject { put("fog",true) })!!
        frame.finish(camera,false,fog=fog.grid,public=true)
        assertNull(frame.decalAt(12,12))
        assertEquals(0,frame.colors[12*32+12])
    }

    @Test fun outlineUsesInkNotBoundsAndDisappearsAfterFog() {
        val frame=DepthFrame(32,32,true)
        val camera=MapCamera(1,1,32f,32f,1f,0f,0f,0f,90f)
        frame.triangle(Vertex(0f,0f,0f),Vertex(64f,0f,0f),Vertex(0f,64f,0f),-1,0,true,face=0)
        val texture=TexturePixels(3,3,IntArray(9) { if (it==4) 0 else -1 })
        val layer=DecalLayer(6,basis,decal,texture)
        frame.applyDecals(camera,mapOf(0 to PaintedOwner(listOf(layer),listOf(up),up)))
        fun marks(selected:Boolean)=buildSet {
            frame.decalOutline(6,selected) { x,end,y -> for (i in x until end) add(i to y) }
        }
        val hover=marks(false)
        val selected=marks(true)
        assertTrue(selected.size>hover.size && selected.containsAll(hover))
        assertTrue((16 to 16) !in selected)
        assertTrue(hover.any { (x,y) -> x in 10..22 && y in 10..22 })
        assertTrue(selected.all { (x,y) -> frame.decalAt(x,y)==null })
        val fog=BattleFog.from(newMapDocument(2,2),buildJsonObject { put("fog",true) })!!
        frame.finish(camera,false,fog=fog.grid,public=true)
        assertTrue(marks(true).isEmpty())
    }

    @Test fun editMoveAndDeletionRoundTripWithoutCreatingAnEmptyField() {
        val scene=JsonObject(newMapDocument(3,3)+("tiles" to Json.parseToJsonElement(
            """[{"id":"floor","modelId":"stone","x":0,"y":0,"rotation":0}]""")))
        val original=MapDraft(buildJsonObject { put("owned",true);put("revision",1);put("document",scene) })
        val first=original.change(scene.saveDecal(decal))
        val second=first.change(first.document.saveDecal(decal.copy(rotation=35f),true))
        assertEquals(35f,Decal.read(second.document.rows("decals").single())!!.rotation)
        val undo=second.undo()
        assertEquals(first.document,undo.document)
        assertEquals(scene,first.change(first.document.deleteDecal(decal.id)).document)
        assertFailsWith<IllegalArgumentException> { first.document.saveDecal(decal) }
        val models=mapOf("stone" to TileModel("stone","Камень","floor",1,1))
        val erased=first.erase("tiles","floor",models)
        assertTrue(erased.document.rows("tiles").isEmpty())
        assertFalse("decals" in erased.document)
        assertEquals(first.document,erased.undo().document)
        val hidden=playerMap(first.document,buildJsonObject { put("fog",true) },models)
        assertTrue(hidden.scene.rows("decals").isEmpty())
        val visible=playerMap(first.document,buildJsonObject { put("fog",false) },models)
        assertEquals(1,visible.scene.rows("decals").size)
    }

    @Test fun dragUsesTheGrabPointAndIgnoresAParallelStep() {
        val grab=hit.copy(position=Vertex(.2f,0f,.3f))
        val next=hit.copy(position=Vertex(.7f,.5f,.8f))
        val moved=assertNotNull(decal.dragTo(grab,next))
        assertEquals(1f,moved.hit.position.x,.0001f)
        assertEquals(1f,moved.hit.position.z,.0001f)
        assertEquals(0f,moved.hit.position.y,.0001f)
        assertEquals(decal.id,moved.id)
        assertNull(decal.dragTo(grab.copy(anchor=DecalAnchor("object","tree")),next))
    }
}
