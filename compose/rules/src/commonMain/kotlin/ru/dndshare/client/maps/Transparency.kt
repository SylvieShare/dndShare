package ru.dndshare.client.maps

import kotlin.math.*

/** Vertices have already been projected. Only the BLEND pass retains them. */
class TranslucentFace(
    val a: Vertex, val b: Vertex, val c: Vertex, val rgb: Int, val owner: Int,
    val ground: Boolean, val paint: FacePaint, val face: Int,
) {
    val firstRow = ceil(minOf(a.y,b.y,c.y) - .5f).toInt()
    val lastRow = floor(maxOf(a.y,b.y,c.y) - .5f).toInt()
}

/**
 * Eight closest fragments per pixel, in descending depth order. A strip is
 * reused for the whole viewport, with no allocation inside the pixel loop.
 * Indexing faces instead of copying their metadata keeps storage below 1.6 MiB.
 */
internal class TransparencyStrip(pixels: Int, private val faces: List<TranslucentFace>) {
    companion object {
        const val PIXELS = 16384
        const val LAYERS = 8
    }

    private val counts = ByteArray(pixels)
    val depth = FloatArray(pixels*LAYERS)
    val colors = IntArray(pixels*LAYERS)
    val sources = IntArray(pixels*LAYERS)
    var simplified = false
        private set

    fun reset() = counts.fill(0)
    fun count(pixel: Int) = counts[pixel].toInt()

    fun add(pixel: Int, z: Float, color: Int, source: Int) {
        val n = count(pixel)
        val start = pixel * LAYERS
        var position = 0
        while (position < n) {
            val current = start + position
            val delta = z - depth[current]
            if (abs(delta) < .00001f) {
                val next = faces[source]
                val prior = faces[sources[current]]
                // Avoid double opacity at a shared edge of the same mesh.
                if (prior.owner == next.owner) {
                    if (next.face < prior.face) put(current,z,color,source)
                    return
                }
                if (next.owner < prior.owner) break
            } else if (delta > 0f) break
            position++
        }
        if (n == LAYERS) {
            simplified = true
            if (position == LAYERS) return
        } else counts[pixel] = (n+1).toByte()
        for (i in start+min(n,LAYERS-1) downTo start+position+1) {
            put(i,depth[i-1],colors[i-1],sources[i-1])
        }
        put(start+position,z,color,source)
    }

    private fun put(i: Int,z: Float,color: Int,source: Int) {
        depth[i] = z
        colors[i] = color
        sources[i] = source
    }
}
