package ru.dndshare.client.maps

import kotlin.math.*

/** Project model-space decals on the final visible fragment of their own mesh only.
 * Owners have an orthogonal local frame, with possible reflection and uniform scale. */
class DecalLayer(val index:Int,frame:OwnerFrame,val decal:Decal,private val texture:TexturePixels) {
    private val point=frame.world(decal.hit.position)
    private val n=decal.hit.normal.unit()
    private val axis=if (abs(n.y)>.95f) Vertex(0f,0f,-1f) else Vertex(0f,1f,0f)
    private val a=axis.cross(n).unit()
    private val b=n.cross(a).unit()
    private val angle=decal.rotation*PI.toFloat()/180f
    private val u=frame.vector(a*cos(angle)+b*sin(angle))*(1f/(decal.width*frame.scale))
    private val v=frame.vector(b*cos(angle)-a*sin(angle))*(1f/(decal.height*frame.scale))
    private val normal=frame.vector(n)
    private val back=-decal.depth*.5f*frame.scale
    private val color=decal.color.removePrefix("#").toInt(16)

    internal fun sample(x:Float,y:Float,z:Float,face:Vertex,light:Float):Int {
        if (normal.dot(face)<.15f) return 0
        val dx=x-point.x
        val dy=y-point.y
        val dz=z-point.z
        val px=.5f+dx*u.x+dy*u.y+dz*u.z
        if (px<0 || px>=1) return 0
        val py=.5f-dx*v.x-dy*v.y-dz*v.z
        if (py<0 || py>=1 || dx*normal.x+dy*normal.y+dz*normal.z<back) return 0
        val pixel=texture.argb[(py*texture.height).toInt()*texture.width+(px*texture.width).toInt()]
        val alpha=((pixel ushr 24)*decal.opacity).roundToInt()
        if (alpha<=0) return 0
        fun component(shift:Int)=(((color ushr shift) and 255)*((pixel ushr shift) and 255)*light/255f)
            .roundToInt().coerceIn(0,255)
        return (alpha shl 24) or (component(16) shl 16) or (component(8) shl 8) or component(0)
    }
}

class PaintedOwner(val layers:List<DecalLayer>,val normals:List<Vertex>,val sun:Vertex)
