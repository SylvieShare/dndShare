package ru.dndshare.client.maps

import kotlin.test.*

class MaterialChannelsTest {
    private val a=TexCoord(0f,0f)
    private val b=TexCoord(1f,0f)
    private val c=TexCoord(0f,1f)
    private val up=Vertex(0f,1f,0f)
    private val side=Vertex(1f,0f,0f)
    private val sky=MapSunlight(defaultSunDirection,Vertex(1f,1f,1f).unit(),false)
    private val material=SurfaceMaterial(metallic=1f,roughness=.85f)

    @Test fun packedMapUsesLinearGreenAndBlueWithoutAffectingAlpha() {
        val image=TexturePixels(2,1,intArrayOf(0x0000ff00,0x005542ff))
        val rgb=0x817461
        val paint=FacePaint(material,channels=MetalRoughMap(a,b,c,null,33071,33071,image),
            surface=SurfaceLight(sky,up,rgb,material))
        val matte=paint.sample(rgb,.1f,.1f)
        val metal=paint.sample(rgb,.8f,.1f)
        assertEquals(255,matte ushr 24)
        assertEquals(SurfaceLight(sky,up,rgb,material.copy(metallic=0f)).colour(),matte and 0xffffff)
        assertEquals(SurfaceLight(sky,up,rgb,material.copy(roughness=.85f*66f/255f)).colour(),metal and 0xffffff)
        assertNotEquals(matte,metal)
        assertEquals(metal,paint.mirrored().copy(surface=paint.surface).sample(rgb,.1f,.8f))
        val mesh=Mesh(listOf(Face(up,side,up,0,paint),Face(side,up,side,0,paint)))
        assertEquals(2,mesh.pixels)
    }

    @Test fun interpolatedNormalsUseInverseTransposeAndPreserveReflections() {
        val matrix=assertNotNull(NormalMatrix.from { p->Vertex(-2*p.x+12f,p.y-3f,p.z+1f) })
        val n=matrix.apply(Vertex(1f,1f,0f).unit())
        assertEquals(0f,n.dot(Vertex(-2f,-1f,0f)),.00001f)
        val transform=FacePaint(material,shading=VertexNormals(up,side,up)).placed(matrix,true)
        assertEquals(-1f,transform.shading!!.c.x,.0001f)
        assertNull(NormalMatrix.from { p->Vertex(0f,p.y,p.z) })
        val rgb=0x4477ff
        val normals=VertexNormals(up,side,up)
        val base=SurfaceLight(sky,up,rgb,material)
        val middle=SurfaceLight(sky,Vertex(1f,1f,0f).unit(),rgb,material)
        assertEquals(base.colour(),base.fragment(-1,normals,-1,null,0f,0f))
        assertEquals(middle.colour(),base.fragment(-1,normals,-1,null,.5f,.2f))
        assertNotEquals(base.colour(),middle.colour())
    }
}
