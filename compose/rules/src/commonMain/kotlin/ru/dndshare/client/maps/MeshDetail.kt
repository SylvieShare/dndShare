package ru.dndshare.client.maps

import kotlin.math.*

private class Cluster {
    var count = 0
    var x = 0.0
    var y = 0.0
    var z = 0.0
    fun add(vertex: Vertex) {
        count++
        x += vertex.x
        y += vertex.y
        z += vertex.z
    }
    fun center() = Vertex((x/count).toFloat(),(y/count).toFloat(),(z/count).toFloat())
}

// Cluster shared vertices together before projection. Dropping every Nth triangle would leave holes.
fun Mesh.simplify(limit: Int): Mesh {
    require(limit >= 12)
    if (faces.size <= limit) return this
    var minX = Float.POSITIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var minZ = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY
    var maxZ = Float.NEGATIVE_INFINITY
    fun expand(p: Vertex) {
        minX = min(minX,p.x); minY = min(minY,p.y); minZ = min(minZ,p.z)
        maxX = max(maxX,p.x); maxY = max(maxY,p.y); maxZ = max(maxZ,p.z)
    }
    for (face in faces) { expand(face.a); expand(face.b); expand(face.c) }
    val extent = maxOf(maxX-minX,maxY-minY,maxZ-minZ)
    if (extent < .000001f) return this
    var grid = sqrt(limit.toFloat()/4f).roundToInt().coerceIn(2,56)
    var source = faces
    while (grid >= 2 && source.size > limit) {
        val scale = grid / extent
        fun cell(p: Vertex): Int = ((p.x-minX)*scale).roundToInt() or
            (((p.y-minY)*scale).roundToInt() shl 6) or (((p.z-minZ)*scale).roundToInt() shl 12)
        val cells = mutableMapOf<Int,Cluster>()
        fun add(p: Vertex) = cells.getOrPut(cell(p)) { Cluster() }.add(p)
        for (face in source) { add(face.a); add(face.b); add(face.c) }
        val points = cells.mapValues { it.value.center() }
        val used = mutableSetOf<Long>()
        val reduced = mutableListOf<Face>()
        for (face in source) {
            val a = cell(face.a)
            val b = cell(face.b)
            val c = cell(face.c)
            if (a == b || b == c || a == c) continue
            val lo = minOf(a,b,c)
            val hi = maxOf(a,b,c)
            val signature = (lo.toLong() shl 36) or ((a+b+c-lo-hi).toLong() shl 18) or hi.toLong()
            if (used.add(signature)) reduced += face.copy(a=points.getValue(a),b=points.getValue(b),c=points.getValue(c))
        }
        if (reduced.isEmpty()) break
        source = reduced
        grid = grid*2/3
    }
    return Mesh(source,true,embedded)
}
