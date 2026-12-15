package ru.dndshare.client.maps

import kotlin.math.*

/** A second UV set may have its own sampler and KHR_texture_transform. */
data class NormalTexture(
    val a:TexCoord,val b:TexCoord,val c:TexCoord,val strength:Float,
    val source:Int?=null,val image:TexturePixels?=null,val wrapS:Int=10497,val wrapT:Int=10497,
) {
    /** Build the tangent frame in world space after all node and placement
     * transforms. Project the light once per face, never per framebuffer pixel. */
    fun light(face:Face,normal:Vertex,sun:Vertex):NormalLight? {
        val pixels=image ?: return null
        if (!strength.isFinite() || strength==0f) return null
        val du=b.u-a.u
        val dv=b.v-a.v
        val eu=c.u-a.u
        val ev=c.v-a.v
        val determinant=du*ev-dv*eu
        if (!determinant.isFinite() || abs(determinant)<1e-10f) return null
        val first=face.b-face.a
        val second=face.c-face.a
        // World-space gradients preserve unequal UV scales and shear.
        val across=second.cross(normal)
        val along=normal.cross(first)
        fun gradient(x:Float,y:Float)=Vertex(across.x*x+along.x*y,across.y*x+along.y*y,across.z*x+along.z*y)
        val tangent=gradient(du,eu)
        val bitangent=gradient(dv,ev)
        val tt=tangent.dot(tangent)
        val bb=bitangent.dot(bitangent)
        val size=max(tt,bb)
        if (!size.isFinite() || size<1e-18f || normal.dot(normal)<.99f) return null
        val scale=1f/sqrt(size)
        return NormalLight(pixels,this,tangent.dot(sun)*scale,bitangent.dot(sun)*scale,normal.dot(sun),
            tt/size,bb/size,2f*tangent.dot(bitangent)/size)
    }
}

/** Linear RGB values represent directions, not colours. Scale affects X/Y
 * only. A degenerate texel falls back to the geometric face normal. */
class NormalLight internal constructor(
    private val image:TexturePixels,private val map:NormalTexture,
    private val tx:Float,private val ty:Float,private val tz:Float,
    private val xx:Float,private val yy:Float,private val xy:Float,
) {
    fun power(u:Float,v:Float)=diffusePower(cosine(u,v))

    fun cosine(u:Float,v:Float,normalCosine:Float=tz):Float {
        val pixel=image.texel(map.a,map.b,map.c,u,v,map.wrapS,map.wrapT)
        val x=(((pixel ushr 16) and 255)*2-255)*map.strength
        val y=(((pixel ushr 8) and 255)*2-255)*map.strength
        val z=((pixel and 255)*2-255).toFloat()
        val length2=x*x*xx+y*y*yy+x*y*xy+z*z
        val dot=if (length2>0f && length2.isFinite()) (x*tx+y*ty+z*normalCosine)/sqrt(length2) else normalCosine
        return dot.coerceIn(0f,1f)
    }
}

fun diffusePower(dot:Float)=.56f+dot.coerceIn(0f,1f)*.75f
