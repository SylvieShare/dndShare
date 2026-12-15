package ru.dndshare.client.maps

import kotlin.math.*

/** Only self-contained, single-face 2D textures. Validate dimensions, index and byte ranges
 * before crossing the native boundary or allocating an output buffer. */
data class BasisLevel(val index: Int,val width: Int,val height: Int) {
    companion object {
        private val signature = listOf(0xab,0x4b,0x54,0x58,0x20,0x32,0x30,0xbb,0x0d,0x0a,0x1a,0x0a)
        fun select(data: ByteArray, maximum: Int = 256): BasisLevel? {
            if (data.size !in 104..Geometry.MAX_BYTES || maximum !in 1..1024) return null
            fun u8(i: Int) = data[i].toInt() and 255
            fun u32(i: Int) = u8(i) or (u8(i+1) shl 8) or (u8(i+2) shl 16) or (u8(i+3) shl 24)
            if (signature.indices.any { u8(it)!=signature[it] } || u32(12)!=0 || u32(16)!=1 ||
                u32(28)!=0 || u32(32) !in 0..1 || u32(36)!=1 || u32(44) !in 0..2) return null
            val w = u32(20)
            val h = u32(24)
            val count = u32(40)
            if (w !in 1..8192 || h !in 1..8192 || count !in 1..14 || 80+count*24>data.size) return null
            val sections = mutableListOf(0 until (80+24*count))
            fun reserve(offset: Int, size: Int): Boolean {
                if (offset<0 || size<=0 || offset.toLong()+size>data.size) return false
                val range = offset until offset+size
                if (sections.any { it.last>=range.first && it.first<=range.last }) return false
                sections.add(range)
                return true
            }
            if (!reserve(u32(48),u32(52))) return null
            if ((u32(56)!=0 || u32(60)!=0) && !reserve(u32(56),u32(60))) return null
            if (u32(68)!=0 || u32(76)!=0) return null
            if ((u32(64)!=0 || u32(72)!=0) && !reserve(u32(64),u32(72))) return null
            var selected: BasisLevel? = null
            for (i in 0 until count) {
                val start = 80+i*24
                val at = u32(start)
                val size = u32(start+8)
                val unpacked = u32(start+16)
                if (u32(start+4)!=0 || u32(start+12)!=0 || u32(start+20)!=0 || at<80+24*count ||
                    !reserve(at,size) || unpacked !in 0..(96*1024*1024)) return null
                val width = maxOf(1,w shr i)
                val height = maxOf(1,h shr i)
                if (selected==null && maxOf(width,height)<=maximum) {
                    if (unpacked>8*1024*1024) return null
                    selected=BasisLevel(i,width,height)
                }
            }
            return selected
        }
    }
}

class TexturePixels(val width: Int,val height: Int,val argb: IntArray) {
    init { require(width in 1..1024 && height in 1..1024 && argb.size == width*height) }
    companion object {
        fun rgba(level: BasisLevel, bytes: ByteArray): TexturePixels {
            require(level.width in 1..1024 && level.height in 1..1024 && bytes.size==level.width*level.height*4)
            fun u(i: Int) = bytes[i].toInt() and 255
            return TexturePixels(level.width,level.height,IntArray(bytes.size/4) { i ->
                val j = i*4
                (u(j+3) shl 24) or (u(j) shl 16) or (u(j+1) shl 8) or u(j+2)
            })
        }
    }
}

data class TexCoord(val u: Float,val v: Float)
enum class AlphaMode { Opaque,Mask,Blend }

data class SurfaceMaterial(
    val source: Int? = null,val texture: TexturePixels? = null,val wrapS: Int = 10497,val wrapT: Int = 10497,
    val opacity: Float = 1f,val alphaMode: AlphaMode = AlphaMode.Opaque,val cutoff: Float = .5f,
    val doubleSided: Boolean = false,val unlit: Boolean = false,
    val metallic:Float=0f,val roughness:Float=1f,val emissive:Vertex?=null,
)

private fun coordinate(v: Float, size: Int, wrap: Int): Int {
    val n = when (wrap) {
        33071 -> v.coerceIn(0f,1f)
        33648 -> 1f-abs(v-2f*floor(v/2f)-1f)
        else -> v-floor(v)
    }
    return (n*size).toInt().coerceIn(0,size-1)
}

internal fun TexturePixels.texel(a:TexCoord,b:TexCoord,c:TexCoord,u:Float,v:Float,wrapS:Int,wrapT:Int):Int {
    val x=coordinate(a.u+(b.u-a.u)*u+(c.u-a.u)*v,width,wrapS)
    val y=coordinate(a.v+(b.v-a.v)*u+(c.v-a.v)*v,height,wrapT)
    return argb[y*width+x]
}

data class FacePaint(
    val material: SurfaceMaterial,val a: TexCoord? = null,val b: TexCoord? = null,val c: TexCoord? = null,
    val normals:NormalTexture?=null,val light:NormalLight?=null,val surface:SurfaceLight?=null,
    val channels:MetalRoughMap?=null,val shading:VertexNormals?=null,
) {
    fun mirrored()=copy(b=c,c=b,normals=normals?.copy(b=normals.c,c=normals.b),
        channels=channels?.copy(b=channels.c,c=channels.b),
        shading=shading?.copy(b=shading.c,c=shading.b),light=null,surface=null)

    fun placed(matrix:NormalMatrix?,mirror:Boolean):FacePaint {
        val p=if(mirror) mirrored() else this
        val smooth=p.shading ?: return p
        return p.copy(shading=matrix?.let { smooth.transform(it) })
    }

    /** Barycentric interpolation is affine for orthographic projection. */
    fun sample(base: Int, u: Float,v: Float): Int {
        val image = material.texture
        var pixel = -1
        if (image!=null && a!=null && b!=null && c!=null) {
            pixel=image.texel(a,b,c,u,v,material.wrapS,material.wrapT)
        }
        val alpha = when (material.alphaMode) {
            AlphaMode.Opaque -> 255
            AlphaMode.Mask -> if ((pixel ushr 24)*material.opacity < 255f*material.cutoff) return 0 else 255
            AlphaMode.Blend -> ((pixel ushr 24)*material.opacity).roundToInt()
        }
        if (surface!=null) {
            val value=if (shading!=null || channels?.image!=null)
                surface.fragment(pixel,shading,channels?.texel(u,v) ?: -1,light,u,v)
            else if (light==null) surface.colour(pixel) else surface.colour(pixel,light.cosine(u,v))
            return (alpha shl 24) or value
        }
        val brightness=light?.power(u,v) ?: 1f
        fun component(shift: Int):Int {
            val channel=(base ushr shift) and 255
            val lit=if (brightness!=1f) (channel*brightness).roundToInt().coerceIn(0,255) else channel
            return (lit*((pixel ushr shift) and 255)+127)/255
        }
        return (alpha shl 24) or (component(16) shl 16) or (component(8) shl 8) or component(0)
    }
}

class EmbeddedTexture(val bytes: ByteArray,val mime: String)

/** Shared once per source and per primitive. Drop compressed buffers after decoding. */
suspend fun Mesh.withTextures(decode: suspend (EmbeddedTexture) -> TexturePixels?): Mesh {
    if (embedded.isEmpty()) return this
    val decoded = mutableMapOf<Int,TexturePixels?>()
    var missing = false
    // Resolve base colours before detail maps when the scene budget is tight.
    suspend fun load(id:Int?) {
        if (id==null || id in decoded) return
        val image=embedded[id]?.let { decode(it) }
        decoded[id]=image
        if (image==null) missing=true
    }
    faces.forEach { load(it.paint?.material?.source) }
    faces.forEach { load(it.paint?.normals?.source) }
    faces.forEach { load(it.paint?.channels?.source) }
    val materials = mutableMapOf<SurfaceMaterial,SurfaceMaterial>()
    val ready = faces.map { face ->
        val paint=face.paint ?: return@map face
        val surface=paint.material
        val replacement=materials.getOrPut(surface) {
            surface.source?.let { surface.copy(source=null,texture=decoded[it]) } ?: surface
        }
        val normal=paint.normals?.let { layer ->
            if (layer.source==null) layer
            else decoded[layer.source]?.let { layer.copy(source=null,image=it) }
        }
        val channels=paint.channels?.let { map->
            if(map.source==null) map else decoded[map.source]?.let { map.copy(source=null,image=it) }
        }
        face.copy(paint=paint.copy(material=replacement,normals=normal,channels=channels))
    }
    return Mesh(ready,limited || missing)
}
