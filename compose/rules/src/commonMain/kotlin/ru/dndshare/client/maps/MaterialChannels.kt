package ru.dndshare.client.maps

import kotlin.math.abs

/** glTF stores linear roughness in G and metallic in B. They can use a
 * different UV set, wrap mode and texture transform than base colour. */
data class MetalRoughMap(
    val a:TexCoord,val b:TexCoord,val c:TexCoord,val source:Int?,val wrapS:Int,val wrapT:Int,
    val image:TexturePixels?=null,
) {
    fun texel(u:Float,v:Float)=image?.texel(a,b,c,u,v,wrapS,wrapT) ?: -1
}

/** Columns of the inverse transpose up to a common positive scale. */
class NormalMatrix private constructor(private val x:Vertex,private val y:Vertex,private val z:Vertex,private val sign:Float) {
    fun apply(n:Vertex):Vertex=Vertex(
        (x.x*n.x+y.x*n.y+z.x*n.z)*sign,
        (x.y*n.x+y.y*n.y+z.y*n.z)*sign,
        (x.z*n.x+y.z*n.y+z.z*n.z)*sign,
    ).unit()

    companion object {
        private fun columns(a:Vertex,b:Vertex,c:Vertex):NormalMatrix? {
            val x=b.cross(c)
            val det=a.dot(x)
            if(!det.isFinite() || abs(det)<1e-14f)return null
            return NormalMatrix(x,c.cross(a),a.cross(b),if(det<0f) -1f else 1f)
        }

        fun from(matrix:FloatArray):NormalMatrix? {
            fun column(i:Int)=Vertex(matrix[i],matrix[i+1],matrix[i+2])
            return columns(column(0),column(4),column(8))
        }

        fun from(project:(Vertex)->Vertex):NormalMatrix? {
            val at=project(Vertex(0f,0f,0f))
            return columns(project(Vertex(1f,0f,0f))-at,project(Vertex(0f,1f,0f))-at,project(Vertex(0f,0f,1f))-at)
        }
    }
}

data class VertexNormals(val a:Vertex,val b:Vertex,val c:Vertex) {
    fun transform(matrix:NormalMatrix)=VertexNormals(matrix.apply(a),matrix.apply(b),matrix.apply(c))
}
