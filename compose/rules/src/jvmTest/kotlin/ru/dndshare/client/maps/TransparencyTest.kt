package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import kotlin.test.*

class TransparencyTest {
    private val camera = MapCamera(4,4,16f,16f,1f,0f,0f,0f,90f)
    private val red = 0xffff0000.toInt()
    private val blue = 0xff0000ff.toInt()
    private val black = 0xff000000.toInt()
    private fun face(id:Int, rgb:Int, left:Float, right:Float=left, opacity:Float=.5f, size:Float=32f) =
        TranslucentFace(Vertex(0f,0f,left),Vertex(size,0f,right),Vertex(0f,size,left),rgb,id,true,
            FacePaint(SurfaceMaterial(opacity=opacity,alphaMode=AlphaMode.Blend)),id+30)

    private fun frame(z:Float=0f) = DepthFrame(16,16,true).apply {
        triangle(Vertex(0f,0f,z),Vertex(32f,0f,z),Vertex(0f,32f,z),black,0)
    }

    @Test fun orderChangesAtIntersectionAndTheFrontIsPickableInBothOrders() {
        val a = face(1,red,1f,9f)
        val b = face(2,blue,5f,-3f)
        val layers = listOf(a,b)
        for (pair in listOf(layers,layers.reversed())) {
            val result = frame()
            result.blend(pair,camera)
            assertEquals(2,result.owner(1,1))
            assertEquals(32,result.faceAt(1,1))
            assertEquals(1,result.owner(14,1))
            assertEquals(31,result.faceAt(14,1))
            assertEquals(0xff3f0080.toInt(),result.colors[17])
            assertEquals(0xff80003f.toInt(),result.colors[30])
            assertEquals(camera.world(14.5f,1.5f,4.625f),result.position(14,1,camera))
            assertFalse(result.simplifiedTransparency)
        }
    }

    @Test fun opaqueAndFullyClearLayersDoNotLeakOrStealSelection() {
        val result = frame(3f)
        result.blend(listOf(face(1,red,2f),face(2,blue,4f,opacity=0f)),camera)
        assertEquals(0,result.owner(7,7))
        assertEquals(black,result.colors[119])
        val glass = frame()
        glass.blend(listOf(face(1,red,2f),face(2,blue,4f,opacity=1f)),camera)
        assertEquals(blue,glass.colors[119])
        assertEquals(2,glass.owner(7,7))
    }

    @Test fun adjacentTrianglesShareOneLayerAtTheSeam() {
        val first = face(4,red,2f,size=16f)
        val second = TranslucentFace(Vertex(16f,16f,2f),first.c,first.b,red,4,true,first.paint,35)
        val result = frame()
        result.blend(listOf(second,first),camera)
        assertTrue(result.colors.all { it==0xff800000.toInt() })
        assertEquals(34,result.faceAt(8,7))
    }

    @Test fun stripLimitKeepsNearestLayersWithoutTearingAtBoundaries() {
        val layers = (1..13).map { face(it,if(it%2==0) red else blue,it.toFloat(),size=1024f) }
        fun render(data:List<TranslucentFace>) = DepthFrame(512,512).apply { blend(data,camera) }
        val expected = render(layers.takeLast(8))
        val full = render(layers)
        val reversed = render(layers.reversed())
        assertFalse(expected.simplifiedTransparency)
        assertTrue(full.simplifiedTransparency && reversed.simplifiedTransparency)
        assertContentEquals(expected.colors,full.colors)
        assertContentEquals(expected.colors,reversed.colors)
        for (y in 0..511) assertEquals(13,reversed.owner(511,y))
    }

    @Test fun publicGlassNeverRevealsBackingColorOrLayersInsideFog() {
        val document = Json.parseToJsonElement("""{"width":4,"height":4,"zones":[{"id":"open","cells":[8,9,10,11,12,13,14,15]}]}""").jsonObject
        val state = Json.parseToJsonElement("""{"fog":true,"zones":{"open":"visible"}}""").jsonObject
        val fog = requireNotNull(BattleFog.from(document,state)).grid
        val angle = camera.copy(pitch=45f)
        val result = frame(-1.5f)
        val background = angle.world(8.5f,8.5f,-1.5f)
        assertEquals(Sight.Hidden,fog.sight(background.x,background.z))
        val front = angle.world(8.5f,8.5f,1.5f)
        assertEquals(Sight.Visible,fog.sight(front.x,front.z))
        result.blend(listOf(face(1,red,-1.2f),face(2,blue,1.5f)),angle,fog)
        result.finish(angle,false,fog=fog,public=true)
        assertEquals(0x800000ff.toInt(),result.colors[136])
        assertEquals(2,result.owner(8,8))
        assertNull(result.owner(8,0))
    }
}
