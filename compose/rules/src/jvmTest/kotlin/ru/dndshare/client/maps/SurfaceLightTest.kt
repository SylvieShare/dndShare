package ru.dndshare.client.maps

import kotlin.math.*
import kotlin.test.*

class SurfaceLightTest {
    private val eye=Vertex(1f,1f,1f).unit()
    private val normal=Vertex(0f,1f,0f)
    private val env=MapSunlight(defaultSunDirection,eye,false)
    private val paint=SurfaceMaterial(roughness=.8f)
    private fun channels(c:Int)=listOf((c ushr 16) and 255,(c ushr 8) and 255,c and 255)

    @Test fun calibrateBoxFacesAgainstTheTwoWebTextures() {
        // Same pixels from the decoded BasisLZ and UASTC images. Reference
        // samples come from inside the visible faces at the isometric pose.
        fun compare(n:Vertex,pixel:Int,expected:List<Int>) {
            val value=channels(SurfaceLight(env,n,-1,paint).colour(pixel))
            assertTrue(value.zip(expected).all { (a,b) -> abs(a-b)<=8 },"$value vs. $expected")
        }
        compare(normal,0xbd4120,listOf(228,101,62))
        compare(normal,0x2083c5,listOf(88,171,212))
        compare(Vertex(0f,0f,1f),0x2083c5,listOf(0,87,149))
        compare(Vertex(0f,0f,1f),0xbd4120,listOf(136,22,13))
        compare(Vertex(1f,0f,0f),0x2383c8,listOf(0,83,147))
        compare(Vertex(1f,0f,0f),0xbf401f,listOf(133,20,11))
    }

    @Test fun darkRoomsKeepEmissionAndMetalChangesTheSpecularResponse() {
        val dark=MapSunlight(Vertex(0f,0f,0f),eye,true)
        val lit=SurfaceLight(env,normal,-1,paint).colour()
        val night=SurfaceLight(dark,normal,-1,paint).colour()
        assertTrue(channels(lit).sum()>channels(night).sum())
        assertEquals(0,SurfaceLight(dark,normal,0,paint).colour())
        val hot=SurfaceLight(dark,normal,0,paint.copy(emissive=Vertex(.7f,.1f,.01f))).colour()
        val (r,g,b)=channels(hot)
        assertTrue(r>g && g>b && r>170)
        val metal=paint.copy(metallic=1f)
        assertNotEquals(lit,SurfaceLight(env,normal,-1,metal).colour())
        // Use the mirror direction so that we observe the peak of the lobe,
        // rather than two equal quantized whites away from the highlight.
        val headOn=MapSunlight(normal,normal,false)
        val rough=SurfaceLight(headOn,normal,0x353535,paint).colour()
        val polished=SurfaceLight(headOn,normal,0x353535,paint.copy(roughness=.15f)).colour()
        assertTrue(channels(polished).sum()>channels(rough).sum()+200)
        assertEquals(0,SurfaceLight(dark,normal,-1,metal).colour())
    }

    @Test fun maskedSurfaceKeepsTheOriginalAlphaAndUsesBothColourInputs() {
        val image=TexturePixels(2,1,intArrayOf(0x0000ff00,0xff2083c5.toInt()))
        val material=paint.copy(texture=image,alphaMode=AlphaMode.Mask)
        val shader=SurfaceLight(env,normal,0xffaaaaaa.toInt(),material)
        val f=FacePaint(material,TexCoord(0f,0f),TexCoord(1f,0f),TexCoord(0f,1f),surface=shader)
        assertEquals(0,f.sample(-1,0f,.2f))
        val b=f.sample(-1,.8f,.1f)
        assertEquals(255,b ushr 24)
        assertEquals(shader.colour(image.argb[1]),b and 0xffffff)
        assertNotEquals(SurfaceLight(env,normal,-1,material).colour(image.argb[1]),b and 0xffffff)
        val blend=f.copy(material=material.copy(alphaMode=AlphaMode.Blend,opacity=.35f))
        assertEquals(89,blend.sample(-1,.8f,.1f) ushr 24)
    }

    @Test fun noSrgbDoubleEncodingAndBoundedHighlights() {
        for (c in 0..255) assertTrue(abs(c-ModelColour.encode(ModelColour.channel(c,0)))<=1)
        assertEquals(0,ModelColour.display(0f,0f,0f))
        assertEquals(0xffffff,ModelColour.display(200f,200f,200f))
        val grazing=MapSunlight(Vertex(0f,1f,0f),Vertex(1f,0f,0f),false)
        val value=SurfaceLight(grazing,normal,-1,paint.copy(roughness=0f)).colour()
        assertTrue(value in 1..0xffffff)
    }
}
