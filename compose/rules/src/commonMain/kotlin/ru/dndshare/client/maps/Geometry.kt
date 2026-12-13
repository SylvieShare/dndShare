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

data class Face(val a: Vertex, val b: Vertex, val c: Vertex, val rgb: Int)
data class Mesh(val faces: List<Face>)

// GLB is read in memory. Never follow a URI or fetch auxiliary resources from the file.
class Geometry private constructor(private val bytes: ByteArray) {
    companion object {
        const val MAX_BYTES = 2 * 1024 * 1024
        const val MAX_FACES = 12000
        fun read(bytes: ByteArray): Mesh? {
            if (bytes.size !in 28..MAX_BYTES) return null
            return try { Geometry(bytes).load() } catch (_: Exception) { null }
        }
    }

    private fun u8(p: Int) = bytes[p].toInt() and 255
    private fun u16(p: Int) = u8(p) or (u8(p + 1) shl 8)
    private fun int(p: Int) = u16(p) or (u16(p + 2) shl 16)
    private fun float(p: Int) = Float.fromBits(int(p)).also { require(it.isFinite()) }
    private val faces = mutableListOf<Face>()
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
        require("uri" !in root.rows("buffers").single() && root["extensionsRequired"].arrayValue().isEmpty())
        val scene = root["scenes"]!!.jsonArray[root["scene"].number()].jsonObject
        for (n in scene["nodes"].arrayValue()) visit(n.number(-1), emptyList())
        require(faces.isNotEmpty())
        return Mesh(faces)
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

    private class Buffer(val offset: Int, val stride: Int, val count: Int) {
        fun address(index: Int): Int {
            require(index in 0 until count)
            return offset + index * stride
        }
    }

    private fun buffer(index: Int, points: Boolean): Buffer {
        val a = root["accessors"]!!.jsonArray[index].jsonObject
        require("sparse" !in a && a.text("type") == if (points) "VEC3" else "SCALAR")
        val type = a["componentType"].number()
        val size = if (points) { require(type == 5126); 12 }
            else when (type) { 5121 -> 1; 5123 -> 2; 5125 -> 4; else -> error("index format") }
        val view = root["bufferViews"]!!.jsonArray[a["bufferView"].number(-1)].jsonObject
        require(view["buffer"].number() == 0 && "extensions" !in view)
        val base = view["byteOffset"].number()
        val offset = a["byteOffset"].number()
        val limit = view["byteLength"].number()
        val stride = view["byteStride"].number(size)
        val count = a["count"].number()
        require(base >= 0 && limit > 0 && start.toLong() + base + limit <= bytes.size)
        require(count in 1..MAX_FACES*3 && stride in size..252 && (points || stride == size))
        require(offset >= 0 && offset.toLong() + stride * (count - 1) + size <= limit)
        return Buffer(start + base + offset, stride, count)
    }

    private fun primitive(p: JsonObject, chain: List<FloatArray>) {
        require(p["mode"].number(4) == 4 && "targets" !in p && "extensions" !in p)
        val positions = buffer(p["attributes"].objectValue()["POSITION"].number(-1), true)
        val indices = p["indices"]?.let { buffer(it.number(-1), false) }
        val count = indices?.count ?: positions.count
        require(count % 3 == 0 && count / 3 <= MAX_FACES - faces.size)
        val material = root["materials"].arrayValue().getOrNull(p["material"].number(-1)).objectValue()
        val pbr = material["pbrMetallicRoughness"].objectValue()
        require("baseColorTexture" !in pbr)
        val rgba = pbr["baseColorFactor"].arrayValue()
        fun channel(i: Int) = ((rgba.getOrNull(i)?.jsonPrimitive?.float ?: .45f)
            .coerceIn(0f, 1f).pow(1f / 2.2f) * 255).roundToInt()
        val rgb = (channel(0) shl 16) or (channel(1) shl 8) or channel(2)
        fun vertex(i: Int): Vertex {
            val index = if (indices == null) i else {
                val pos = indices.address(i)
                when (indices.stride) { 1 -> u8(pos); 2 -> u16(pos); else -> int(pos) }
            }
            val pos = positions.address(index)
            var v = Vertex(float(pos), float(pos + 4), float(pos + 8))
            for (j in chain.indices.reversed()) {
                val m = chain[j]
                fun row(r: Int) = m[r]*v.x + m[r+4]*v.y + m[r+8]*v.z + m[r+12]
                v = Vertex(row(0), row(1), row(2))
            }
            require(abs(v.x) <= 512 && abs(v.y) <= 512 && abs(v.z) <= 512)
            return v
        }
        for (i in 0 until count step 3) faces += Face(vertex(i), vertex(i + 1), vertex(i + 2), rgb)
    }
}
