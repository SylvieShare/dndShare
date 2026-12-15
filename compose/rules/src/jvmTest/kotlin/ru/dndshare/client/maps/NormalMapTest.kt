package ru.dndshare.client.maps

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.*
import kotlin.test.*
import kotlinx.serialization.json.*

class NormalMapTest {
    private val a=Vertex(0f,0f,0f)
    private val x=Vertex(1f,0f,0f)
    private val y=Vertex(0f,1f,0f)
    private val z=Vertex(0f,0f,1f)
    private val face=Face(a,x,y,0x808080)
    private val sample=TexturePixels(2,1,intArrayOf(0xffff8080.toInt(),0xff008080.toInt()))
    private val layer=NormalTexture(TexCoord(0f,0f),TexCoord(1f,0f),TexCoord(0f,1f),1f,image=sample)

    @Test fun changingSurfaceNormalChangesLightNotDepthOrSelection() {
        val light=assertNotNull(layer.light(face,z,x))
        assertEquals(1.31f,light.power(.1f,.1f),.001f)
        assertEquals(.56f,light.power(.8f,.1f),.001f)
        val paint=FacePaint(SurfaceMaterial(),normals=layer,light=light)
        val frame=DepthFrame(8,8,true)
        frame.triangle(Vertex(0f,0f,4f),Vertex(8f,0f,4f),Vertex(0f,8f,4f),0xff808080.toInt(),7,paint=paint,face=5)
        for (u in listOf(1,5)) {
            assertEquals(7,frame.owner(u,1))
            assertEquals(5,frame.faceAt(u,1))
        }
        assertTrue((frame.colors[9] and 255)>(frame.colors[13] and 255)+70)
    }

    @Test fun rotatedAndMirroredUVsUseWorldPositionsAndCorrectHandedness() {
        val rotated=Face(a,y,Vertex(-1f,0f,0f),0)
        assertTrue(layer.light(rotated,z,y)!!.power(.1f,.1f)>1.30f)
        val reflected=Face(a,y,Vertex(-1f,0f,0f),0)
        val paint=FacePaint(SurfaceMaterial(),layer.a,layer.b,layer.c,layer)
        val flipped=paint.mirrored()
        assertEquals(paint.c,flipped.b)
        val map=assertNotNull(flipped.normals)
        assertEquals(layer.c,map.b)
        assertEquals(.56f,map.light(reflected,z,x)!!.power(.1f,.1f),.001f)
        assertTrue(map.light(reflected,z,x)!!.power(.1f,.8f)>1.30f)
        val green=map.copy(image=TexturePixels(1,1,intArrayOf(0xff80ff80.toInt())))
        assertTrue(green.light(reflected,z,y)!!.power(.1f,.1f)>1.3f)
    }

    @Test fun scaleTransformWrapAndFallbackAreIndependentOfBaseColour() {
        val near=TexturePixels(1,1,intArrayOf(0xffff80ff.toInt()))
        val n=layer.copy(image=near)
        assertTrue(n.light(face,z,x)!!.power(0f,0f)>n.copy(strength=.2f).light(face,z,x)!!.power(0f,0f))
        val stretched=n.copy(c=TexCoord(0f,2f))
        assertTrue(stretched.light(face,z,x)!!.power(0f,0f)<n.light(face,z,x)!!.power(0f,0f))
        assertNull(n.copy(strength=0f).light(face,z,x))
        assertNull(n.copy(c=n.b).light(face,z,x))
        assertNull(n.copy(image=null).light(face,z,x))
        val repeat=layer.copy(a=TexCoord(.75f,0f),b=TexCoord(1.75f,0f),c=TexCoord(.75f,1f))
        assertTrue(repeat.light(face,z,x)!!.power(.4f,.1f)>1.30f)
        assertEquals(.56f,repeat.copy(wrapS=33071).light(face,z,x)!!.power(.4f,.1f),.001f)
        val translucent=FacePaint(SurfaceMaterial(alphaMode=AlphaMode.Blend,opacity=.5f),normals=n,light=n.light(face,z,x))
        assertEquals(128,translucent.sample(-1,0f,0f) ushr 24)
        val hole=translucent.copy(material=SurfaceMaterial(alphaMode=AlphaMode.Mask,opacity=.1f))
        assertEquals(0,hole.sample(-1,0f,0f))
    }

    private fun cube(modify:(JsonObject)->JsonObject):Mesh {
        val raw=requireNotNull(javaClass.getResourceAsStream("/box-pbr-uastc.glb")).use { it.readBytes() }
        val header=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val end=20+header.getInt(12)
        val source=Json.parseToJsonElement(raw.decodeToString(20,end)).jsonObject
        val material=source.getValue("materials").jsonArray.single().jsonObject
        val doc=JsonObject(source+("materials" to JsonArray(listOf(modify(material)))))
        val text=doc.toString().encodeToByteArray()
        val padded=(text.size+3) and -4
        val output=ByteBuffer.allocate(20+padded+raw.size-end).order(ByteOrder.LITTLE_ENDIAN)
        output.put(raw,0,8).putInt(output.capacity()).putInt(padded).putInt(header.getInt(16)).put(text)
        repeat(padded-text.size) { output.put(32.toByte()) }
        output.put(raw,end,raw.size-end)
        return assertNotNull(Geometry.read(output.array()))
    }

    private fun Mesh.decode(block:(EmbeddedTexture)->TexturePixels?):Mesh {
        var value:Result<Mesh>?=null
        val task:suspend ()->Mesh={ withTextures { block(it) } }
        task.startCoroutine(Continuation(EmptyCoroutineContext) { value=it })
        return assertNotNull(value).getOrThrow()
    }

    @Test fun basisIsDecodedAndChargedOnlyOnceEvenWhenSharedAcrossChannels() {
        val model=cube { material ->
            val texture=Json.parseToJsonElement("""{"index":0,"scale":0.4,"extensions":{"KHR_texture_transform":{"offset":[0.25,0]}}}""")
            JsonObject(material+("normalTexture" to texture))
        }
        var calls=0
        val ready=model.decode { calls++;sample }
        assertEquals(1,calls)
        assertEquals(2,ready.pixels)
        assertFalse(ready.approximate)
        for (triangle in ready.faces) {
            val paint=assertNotNull(triangle.paint)
            val map=assertNotNull(paint.normals)
            assertSame(sample,map.image)
            assertSame(sample,paint.material.texture)
            assertEquals(.4f,map.strength)
            assertEquals(.25f,map.a.u-assertNotNull(paint.a).u,.0001f)
        }
    }

    @Test fun plainBaseNormalOnlyUnlitAndUnsupportedCoordinates() {
        fun withNormal(index:Int,unlit:Boolean=false):Mesh=cube { buildJsonObject {
            put("normalTexture",buildJsonObject { put("index",0);put("texCoord",index) })
            if (unlit) put("extensions",buildJsonObject { put("KHR_materials_unlit",buildJsonObject {}) })
        } }
        val normals=withNormal(0)
        val prepared=normals.decode { sample }
        assertEquals(2,prepared.pixels)
        assertTrue(prepared.faces.all { it.paint?.normals?.image===sample && it.paint.material.texture==null })
        val missing=normals.decode { null }
        assertTrue(missing.approximate)
        assertTrue(missing.faces.all { it.paint?.normals==null })
        assertTrue(withNormal(1).approximate)
        assertTrue(withNormal(0,true).embedded.isEmpty())
    }
}
