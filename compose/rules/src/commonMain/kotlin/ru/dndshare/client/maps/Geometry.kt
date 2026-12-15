package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import kotlin.math.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

data class Vertex(val x: Float, val y: Float, val z: Float) {
    operator fun minus(p: Vertex) = Vertex(x - p.x, y - p.y, z - p.z)
    fun cross(p: Vertex) = Vertex(y * p.z - z * p.y, z * p.x - x * p.z, x * p.y - y * p.x)
    fun dot(p: Vertex) = x * p.x + y * p.y + z * p.z
    fun unit(): Vertex {
        val n = sqrt(dot(this)).coerceAtLeast(.000001f)
        return Vertex(x / n, y / n, z / n)
    }
}

data class Face(val a: Vertex, val b: Vertex, val c: Vertex, val rgb: Int, val paint: FacePaint? = null)
data class Mesh(
    val faces: List<Face>,val limited: Boolean = false,val embedded: Map<Int,EmbeddedTexture> = emptyMap(),
) {
    val approximate get() = limited || embedded.isNotEmpty()
    val pixels by lazy {
        val textures=mutableSetOf<TexturePixels>()
        for (face in faces) {
            face.paint?.material?.texture?.let { textures.add(it) }
            face.paint?.normals?.image?.let { textures.add(it) }
            face.paint?.channels?.image?.let { textures.add(it) }
        }
        textures.sumOf { it.argb.size }
    }
}

// GLB is read in memory. Never follow a URI or fetch auxiliary resources from the file.
class Geometry private constructor(private val bytes: ByteArray) {
    companion object {
        const val MAX_BYTES = 4 * 1024 * 1024
        const val MAX_FACES = 160000
        fun read(bytes: ByteArray): Mesh? {
            if (bytes.size !in 28..MAX_BYTES) return null
            return try { Geometry(bytes).load() } catch (_: Exception) { null }
        }
    }

    private fun u8(p: Int) = bytes[p].toInt() and 255
    private fun u16(p: Int) = u8(p) or (u8(p + 1) shl 8)
    private fun int(p: Int) = u16(p) or (u16(p + 2) shl 16)
    private val faces = mutableListOf<Face>()
    private val embedded = mutableMapOf<Int,EmbeddedTexture>()
    private lateinit var root: JsonObject
    private var start = 0
    private val seen = mutableSetOf<Int>()

    private fun load(): Mesh {
        require(int(0) == 0x46546C67 && int(4) == 2 && int(8) == bytes.size && int(16) == 0x4E4F534A)
        val length = int(12)
        require(length in 4..min(bytes.size - 28, 524288))
        val json = bytes.decodeToString(20, 20 + length, throwOnInvalidSequence = true)
        var depth = 0
        var inString = false
        var escape = false
        for (c in json) when {
            escape -> escape = false
            inString && c == '\\' -> escape = true
            c == '"' -> inString = !inString
            !inString && (c == '[' || c == '{') -> require(++depth < 64)
            !inString && (c == ']' || c == '}') -> require(--depth >= 0)
        }
        root = WireJson.parseToJsonElement(json).jsonObject
        start = 28 + length
        require(int(start - 4) == 0x004e4942 && int(start - 8) == bytes.size - start)
        val buffers = root.rows("buffers")
        require(buffers.isNotEmpty() && buffers.none { "uri" in it })
        require(buffers.first()["byteLength"].number() in 1..(bytes.size-start))
        val supported = setOf("EXT_meshopt_compression","KHR_mesh_quantization","KHR_texture_basisu",
            "KHR_materials_unlit","KHR_texture_transform","KHR_materials_ior","KHR_materials_specular","KHR_materials_emissive_strength")
        require(root["extensionsRequired"].arrayValue().all { it.jsonPrimitive.content in supported })
        val scene = root["scenes"]!!.jsonArray[root["scene"].number()].jsonObject
        for (n in scene["nodes"].arrayValue()) visit(n.number(-1), emptyList())
        require(faces.isNotEmpty())
        return Mesh(faces,approximate,embedded).simplify(4600)
    }

    private fun visit(index: Int, parents: List<FloatArray>) {
        require(parents.size < 32 && seen.add(index) && seen.size <= 256)
        val node = root["nodes"]!!.jsonArray[index].jsonObject
        val chain = parents + listOf(node.matrix())
        node["mesh"]?.let { id ->
            val mesh = root["meshes"]!!.jsonArray[id.number(-1)].jsonObject
            for (p in mesh.rows("primitives")) primitive(p, chain)
        }
        for (n in node["children"].arrayValue()) visit(n.number(-1), chain)
    }

    private fun JsonObject.matrix(): FloatArray {
        fun vector(name: String, size: Int) = getValue(name).jsonArray.map { it.jsonPrimitive.float }.also {
            require(it.size == size && it.all(Float::isFinite))
        }
        if ("matrix" in this) return vector("matrix", 16).toFloatArray()
        val (x, y, z, w) = if ("rotation" in this) vector("rotation", 4) else listOf(0f, 0f, 0f, 1f)
        val (a, b, c) = if ("scale" in this) vector("scale", 3) else listOf(1f, 1f, 1f)
        val (u, v, t) = if ("translation" in this) vector("translation", 3) else listOf(0f, 0f, 0f)
        return floatArrayOf(
            a*(1-2*(y*y+z*z)), a*2*(x*y+w*z), a*2*(x*z-w*y), 0f,
            b*2*(x*y-w*z), b*(1-2*(x*x+z*z)), b*2*(y*z+w*x), 0f,
            c*2*(x*z+w*y), c*2*(y*z-w*x), c*(1-2*(x*x+y*y)), 0f,
            u, v, t, 1f,
        )
    }

    private class Buffer(
        val data: ByteArray, val offset: Int, val stride: Int, val count: Int,
        val type: Int, val component: Int, val normalized: Boolean,
    ) {
        fun address(index: Int): Int {
            require(index in 0 until count)
            return offset + index * stride
        }
        private fun u8(p: Int) = data[p].toInt() and 255
        private fun u16(p: Int) = u8(p) or (u8(p+1) shl 8)
        private fun int(p: Int) = u16(p) or (u16(p+2) shl 16)
        fun index(i: Int): Int {
            val p = address(i)
            return when (type) { 5121 -> u8(p); 5123 -> u16(p); 5125 -> int(p); else -> error("index format") }
        }
        fun coordinate(p: Int): Float = when (type) {
            5120 -> if (normalized) max(-1f,data[p].toInt()/127f) else data[p].toFloat()
            5121 -> if (normalized) u8(p)/255f else u8(p).toFloat()
            5122 -> if (normalized) max(-1f,u16(p).toShort()/32767f) else u16(p).toShort().toFloat()
            5123 -> if (normalized) u16(p)/65535f else u16(p).toFloat()
            5126 -> Float.fromBits(int(p)).also { require(it.isFinite()) }
            else -> error("position format")
        }
    }

    private val cache = mutableMapOf<Int,ByteArray>()
    private var decoded = 0L
    private var approximate = false
    private var visitedVertices = 0

    private fun decoded(view: Int, spec: JsonObject, length: Int): ByteArray = cache.getOrPut(view) {
        require(spec["buffer"].number(-1) == 0)
        val count = spec["count"].number()
        val stride = spec["byteStride"].number()
        require(count.toLong()*stride == length.toLong())
        decoded += length
        require(decoded <= 20*1024*1024)
        val at = spec["byteOffset"].number()
        val size = spec["byteLength"].number()
        require(at >= 0 && size > 0 && start.toLong()+at+size <= bytes.size)
        Meshopt.decode(bytes,start+at,size,count,stride,spec.text("mode"),spec.text("filter"))
    }

    private fun buffer(index: Int, points: Boolean, uv: Boolean = false): Buffer {
        val a = root["accessors"]!!.jsonArray[index].jsonObject
        require("sparse" !in a && a.text("type") == if (uv) "VEC2" else if (points) "VEC3" else "SCALAR")
        val type = a["componentType"].number()
        val component = when (type) {
            5120,5121 -> 1
            5122,5123 -> 2
            5125,5126 -> 4
            else -> error("component format")
        }
        require(if (points) type != 5125 else type in setOf(5121,5123,5125))
        val size = if (uv) component*2 else if (points) component*3 else component
        val viewId = a["bufferView"].number(-1)
        val view = root["bufferViews"]!!.jsonArray[viewId].jsonObject
        val extensions = view["extensions"].objectValue()
        val compression = extensions["EXT_meshopt_compression"] as? JsonObject
        val offset = a["byteOffset"].number()
        val limit = view["byteLength"].number()
        val stride = view["byteStride"].number(compression?.get("byteStride").number(size))
        val count = a["count"].number()
        require(count in 1..MAX_FACES*3 && stride in size..256 && (points || stride == size))
        require(offset >= 0 && limit > 0 && offset.toLong() + stride * (count - 1) + size <= limit)
        val raw: ByteArray
        val base: Int
        if (compression == null) {
            require(view["buffer"].number() == 0)
            val at = view["byteOffset"].number()
            require(at >= 0 && start.toLong()+at+limit <= bytes.size)
            base = start + at
            raw = bytes
        } else {
            require(stride == compression["byteStride"].number())
            val mode = compression.text("mode")
            require(if (points) mode == "ATTRIBUTES" else mode == "TRIANGLES" || mode == "INDICES")
            base = 0
            raw = decoded(viewId,compression,limit)
        }
        return Buffer(raw,base+offset,stride,count,type,component,a.flag("normalized"))
    }

    private fun texture(id: Int) = embedded.getOrPut(id) {
        require(embedded.size<8)
        val image = root["images"]!!.jsonArray[id].jsonObject
        require("uri" !in image)
        val mime = image.text("mimeType")
        require(mime in setOf("image/ktx2","image/png","image/webp","image/jpeg"))
        val view = root["bufferViews"]!!.jsonArray[image["bufferView"].number(-1)].jsonObject
        require(view["buffer"].number()==0 && "extensions" !in view)
        val at = view["byteOffset"].number()
        val length = view["byteLength"].number()
        require(at>=0 && length>0 && start.toLong()+at+length<=bytes.size &&
            embedded.values.sumOf { it.bytes.size }+length.toLong()<=MAX_BYTES)
        EmbeddedTexture(bytes.copyOfRange(start+at,start+at+length),mime)
    }

    private fun mapping(ref: JsonObject,p: JsonObject,count: Int,surface: SurfaceMaterial): Pair<SurfaceMaterial,(Int)->TexCoord> {
        val t = root["textures"]!!.jsonArray[ref["index"].number(-1)].jsonObject
        val sampler = root["samplers"].arrayValue().getOrNull(t["sampler"].number(-1)).objectValue()
        val id = (t["extensions"].objectValue()["KHR_texture_basisu"].objectValue()["source"] ?: t["source"]).number(-1)
        val transform = ref["extensions"].objectValue()["KHR_texture_transform"].objectValue()
        val set = (transform["texCoord"] ?: ref["texCoord"]).number()
        val coords = buffer(p["attributes"].objectValue()["TEXCOORD_$set"].number(-1),true,true)
        require(coords.count==count)
        val angle = transform.decimal("rotation")
        val c = cos(angle)
        val s = sin(angle)
        fun n(key: String,i: Int,d: Float) = transform[key].arrayValue().getOrNull(i)?.jsonPrimitive?.floatOrNull ?: d
        val tx = n("offset",0,0f)
        val ty = n("offset",1,0f)
        val sx = n("scale",0,1f)
        val sy = n("scale",1,1f)
        require(listOf(tx,ty,sx,sy).all { it.isFinite() && abs(it)<=65536 })
        texture(id)
        val prepared = surface.copy(source=id,wrapS=sampler["wrapS"].number(10497),wrapT=sampler["wrapT"].number(10497))
        val points = arrayOfNulls<TexCoord>(count)
        fun read(index: Int): TexCoord {
            points[index]?.let { return it }
            val at = coords.address(index)
            val u = coords.coordinate(at)*sx
            val v = coords.coordinate(at+coords.component)*sy
            require(abs(u)<=1e7f && abs(v)<=1e7f)
            return TexCoord(tx+c*u-s*v,ty+s*u+c*v).also { points[index]=it }
        }
        return prepared to ::read
    }

    private fun vertexNormals(index:Int,count:Int,chain:List<FloatArray>):Array<Vertex> {
        val raw=buffer(index,true)
        require(raw.count==count && count<=MAX_FACES*4-visitedVertices)
        val matrices=chain.asReversed().map { requireNotNull(NormalMatrix.from(it)) }
        return Array(count) { i->
            val p=raw.address(i)
            val step=raw.component
            var n=Vertex(raw.coordinate(p),raw.coordinate(p+step),raw.coordinate(p+2*step)).unit()
            for (matrix in matrices) n=matrix.apply(n)
            require(n.dot(n) in .99f..1.01f)
            n
        }
    }

    private fun primitive(p: JsonObject, chain: List<FloatArray>) {
        require(p["mode"].number(4) == 4 && "targets" !in p && "extensions" !in p)
        val positions = buffer(p["attributes"].objectValue()["POSITION"].number(-1), true)
        val indices = p["indices"]?.let { buffer(it.number(-1), false) }
        val count = indices?.count ?: positions.count
        require(count % 3 == 0 && count / 3 <= MAX_FACES - faces.size)
        val material = root["materials"].arrayValue().getOrNull(p["material"].number(-1)).objectValue()
        val pbr = material["pbrMetallicRoughness"].objectValue()
        val textured = "baseColorTexture" in pbr
        val rgba = pbr["baseColorFactor"].arrayValue()
        val mode = when (material.text("alphaMode")) {
            "MASK" -> AlphaMode.Mask
            "BLEND" -> AlphaMode.Blend
            else -> AlphaMode.Opaque
        }
        val alpha = rgba.getOrNull(3)?.jsonPrimitive?.floatOrNull?.takeIf { it.isFinite() } ?: 1f
        val emissive=material["emissiveFactor"].arrayValue()
        val energy=material["extensions"].objectValue()["KHR_materials_emissive_strength"].objectValue()
            .decimal("emissiveStrength",1f).coerceIn(0f,1000f)
        fun emission(i:Int)=((emissive.getOrNull(i) as? JsonPrimitive)?.floatOrNull
            ?.takeIf { it.isFinite() } ?: 0f).coerceIn(0f,1f)*energy
        val plain = SurfaceMaterial(opacity=alpha.coerceIn(0f,1f),alphaMode=mode,
            metallic=pbr.decimal("metallicFactor",if (pbr.isEmpty()) 0f else 1f).coerceIn(0f,1f),
            roughness=pbr.decimal("roughnessFactor",1f).coerceIn(0f,1f),
            emissive=if (emissive.isEmpty()) null else Vertex(emission(0),emission(1),emission(2)),
            cutoff=material.decimal("alphaCutoff",.5f).coerceIn(0f,1f),doubleSided=material.flag("doubleSided"),
            unlit="KHR_materials_unlit" in material["extensions"].objectValue())
        val mapping = if (textured) {
            runCatching { mapping(pbr["baseColorTexture"].objectValue(),p,positions.count,plain) }
                .onFailure { approximate=true }.getOrNull()
        } else null
        val normal=material["normalTexture"].objectValue()
        val strength=normal.decimal("scale",1f)
        val relief=if (!plain.unlit && normal.isNotEmpty() && strength!=0f) {
            runCatching {
                require(strength.isFinite() && abs(strength)<=1024)
                this.mapping(normal,p,positions.count,plain)
            }.onFailure { approximate=true }.getOrNull()
        } else null
        val combined=pbr["metallicRoughnessTexture"].objectValue()
        val factors=if (!plain.unlit && combined.isNotEmpty()) runCatching {
            this.mapping(combined,p,positions.count,plain)
        }.onFailure { approximate=true }.getOrNull() else null
        val smooth=if (plain.unlit) null else p["attributes"].objectValue()["NORMAL"]?.let { ref->
            runCatching { vertexNormals(ref.number(-1),positions.count,chain) }.onFailure { approximate=true }.getOrNull()
        }
        val coating = mapping?.first ?: plain
        val solid = if (coating==SurfaceMaterial()) null else FacePaint(coating)
        fun channel(i:Int):Int {
            val linear=(rgba.getOrNull(i) as? JsonPrimitive)?.floatOrNull?.takeIf { it.isFinite() }
                ?: if (textured) 1f else .45f
            val srgb=ModelColour.encode(linear)
            return if (textured && mapping==null) (srgb*157+127)/255 else srgb
        }
        val rgb = (channel(0) shl 16) or (channel(1) shl 8) or channel(2)
        visitedVertices += positions.count
        require(visitedVertices <= MAX_FACES*4)
        val vertices = arrayOfNulls<Vertex>(positions.count)
        fun vertex(i: Int): Vertex {
            val index = indices?.index(i) ?: i
            val pos = positions.address(index)
            vertices[index]?.let { return it }
            val step = positions.component
            var v = Vertex(positions.coordinate(pos),positions.coordinate(pos+step),positions.coordinate(pos+2*step))
            for (j in chain.indices.reversed()) {
                val m = chain[j]
                fun row(r: Int) = m[r]*v.x + m[r+4]*v.y + m[r+8]*v.z + m[r+12]
                v = Vertex(row(0), row(1), row(2))
            }
            require(abs(v.x) <= 512 && abs(v.y) <= 512 && abs(v.z) <= 512)
            vertices[index] = v
            return v
        }
        for (i in 0 until count step 3) {
            val ia=indices?.index(i) ?: i
            val ib=indices?.index(i+1) ?: i+1
            val ic=indices?.index(i+2) ?: i+2
            val layer=relief?.let { (params,coord) ->
                val ta=coord(ia)
                val tb=coord(ib)
                val tc=coord(ic)
                if (abs((tb.u-ta.u)*(tc.v-ta.v)-(tb.v-ta.v)*(tc.u-ta.u))<1e-10f) {
                    approximate=true
                    null
                } else NormalTexture(ta,tb,tc,strength,source=params.source,wrapS=params.wrapS,wrapT=params.wrapT)
            }
            val paint=mapping?.second?.let { coord ->
                FacePaint(coating,coord(ia),coord(ib),coord(ic),layer)
            } ?: if (layer!=null) FacePaint(coating,normals=layer) else solid
            val channels=factors?.let { (params,coord)->
                MetalRoughMap(coord(ia),coord(ib),coord(ic),params.source,params.wrapS,params.wrapT)
            }
            val shading=smooth?.let { VertexNormals(it[ia],it[ib],it[ic]) }
            val ready=if (channels==null && shading==null) paint else
                (paint ?: FacePaint(coating)).copy(channels=channels,shading=shading)
            faces += Face(vertex(i),vertex(i+1),vertex(i+2),rgb,ready)
        }
    }
}
