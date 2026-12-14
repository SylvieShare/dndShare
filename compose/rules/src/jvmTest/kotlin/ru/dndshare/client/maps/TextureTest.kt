package ru.dndshare.client.maps

import kotlin.test.*

class TextureTest {
    private fun resource(name: String) = requireNotNull(javaClass.getResourceAsStream("/$name")).use { it.readBytes() }

    @Test fun glbKeepsSharedEmbeddedKtxAndUvsAcrossSimplification() {
        for (name in listOf("box-pbr-basis-lz","box-pbr-uastc","box-water-blend","box-water-mask")) {
            val model = assertNotNull(Geometry.read(resource("$name.glb")))
            val file = model.embedded.values.single()
            assertEquals("image/ktx2",file.mime)
            assertEquals(BasisLevel(0,32,32),BasisLevel.select(file.bytes))
            assertEquals(BasisLevel(2,8,8),BasisLevel.select(file.bytes,8))
            assertTrue(model.faces.all { it.paint?.a!=null && it.paint.b!=null && it.paint.c!=null })
            val material = model.faces.first().paint!!.material
            assertEquals(0,material.source)
            if (name.endsWith("blend")) assertEquals(AlphaMode.Blend,material.alphaMode)
            if (name.endsWith("mask")) assertEquals(AlphaMode.Mask,material.alphaMode)
        }
    }

    @Test fun boundsMipOffsetsAndRejectsOversizeDeclarations() {
        for (name in listOf("checker-uastc.ktx2","checker-basis-lz.ktx2")) {
            val bytes = resource(name)
            assertNull(BasisLevel.select(bytes.copyOf(90)))
            assertNull(BasisLevel.select(bytes.copyOf(bytes.size-1)))
            for (p in listOf(0,12,16,22,28,32,36,40,44,48,52,56,60,68,76,80,84,88,92,100)) {
                val bad = bytes.copyOf()
                bad[p] = 127
                assertNull(BasisLevel.select(bad),"offset $p")
            }
        }
    }

    @Test fun textureSamplesUseCoordinatesAndIndependentWrapAxes() {
        val image = TexturePixels.rgba(BasisLevel(0,2,2),byteArrayOf(-1,0,0,-1,0,-1,0,-1,
            0,0,-1,-1,-1,-1,-1,-1))
        val material = SurfaceMaterial(texture=image,wrapT=33071)
        val paint = FacePaint(material,TexCoord(0f,0f),TexCoord(1f,0f),TexCoord(0f,1f))
        assertEquals(0xffff0000.toInt(),paint.sample(-1,.1f,.1f))
        assertEquals(0xff00ff00.toInt(),paint.sample(-1,.9f,.1f))
        assertEquals(0xff0000ff.toInt(),paint.sample(-1,-.8f,1.1f))
        assertEquals(-1,paint.copy(material=material.copy(wrapS=33648)).sample(-1,-.8f,1.1f))
    }

    @Test fun cutoutsNeverWriteDepthAndTranslucencyBlendsAgainstOpaqueFragments() {
        val frame = DepthFrame(8,8)
        fun draw(z: Float, color: Int,id: Int,paint: FacePaint? = null) =
            frame.triangle(Vertex(0f,0f,z),Vertex(8f,0f,z),Vertex(0f,8f,z),color,id,paint=paint)
        draw(0f,0xff0000ff.toInt(),1)
        val mask = FacePaint(SurfaceMaterial(opacity=.35f,alphaMode=AlphaMode.Mask,cutoff=.6f))
        draw(4f,-1,2,mask)
        assertEquals(1,frame.owner(1,1))
        draw(2f,0xffff0000.toInt(),3,FacePaint(SurfaceMaterial(opacity=.5f,alphaMode=AlphaMode.Blend)))
        assertEquals(3,frame.owner(1,1))
        assertEquals(0xff80007f.toInt(),frame.colors[9])
        draw(-1f,-1,4)
        assertEquals(0xff80007f.toInt(),frame.colors[9])
    }
}
