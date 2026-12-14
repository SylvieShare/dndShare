package ru.dndshare.client.maps

import kotlin.math.*

/** Sample at one eighth of a cell, like the Vue shader. Concealed edges round outwards.
 * For many overlapping regions a two-dimensional difference array bounds the work by
 * the number of rectangles plus the number of samples, independent of overlap depth. */
class FogGrid internal constructor(fog: BattleFog) {
    val width = fog.width * 8
    val height = fog.height * 8
    private val samples = ByteArray(width*height) { fog.default.ordinal.toByte() }
    val cleared get() = samples.all { it.toInt()==Sight.Visible.ordinal }
    val hasContent get() = samples.any { it.toInt()!=Sight.Hidden.ordinal }

    init {
        var prefix: IntArray? = null
        val stride = width+1
        for (level in Sight.entries) {
            val rects = fog.rectangles.filter { it.sight==level }
            if (rects.isEmpty()) continue
            val many = rects.size>24
            if (many) {
                if (prefix == null) prefix = IntArray(stride*(height+1))
                else prefix.fill(0)
            }
            val delta = if (many) prefix else null
            val hidden = level==Sight.Hidden
            val value = level.ordinal.toByte()
            for (r in rects) {
                fun start(n: Float, max: Int) = (if (hidden) floor(n*8) else ceil(n*8)).toInt().coerceIn(0,max)
                fun end(n: Float, max: Int) = (if (hidden) ceil(n*8) else floor(n*8)).toInt().coerceIn(0,max)
                val x0 = start(r.x,width)
                val y0 = start(r.y,height)
                val x1 = end(r.x+r.w,width)
                val y1 = end(r.y+r.h,height)
                if (x1<=x0 || y1<=y0) continue
                if (delta==null) for (y in y0 until y1) samples.fill(value,y*width+x0,y*width+x1)
                else {
                    delta[y0*stride+x0]++
                    delta[y1*stride+x0]--
                    delta[y0*stride+x1]--
                    delta[y1*stride+x1]++
                }
            }
            if (delta!=null) {
                for (y in 0 until height) {
                    var row = 0
                    for (x in 0 until width) {
                        val i = y*stride+x
                        row += delta[i]
                        val count = row + if (y==0) 0 else delta[i-stride]
                        delta[i] = count
                        if (count>0) samples[y*width+x] = value
                    }
                }
            }
        }
    }

    internal fun hide(tile: TileView) {
        for (y in tile.y*8 until (tile.y+tile.height)*8)
            samples.fill(0,y*width+tile.x*8,y*width+(tile.x+tile.width)*8)
    }

    fun sight(x: Float,y: Float): Sight {
        if (x<0 || y<0 || x*8>=width || y*8>=height || x.isNaN() || y.isNaN()) return Sight.Hidden
        return Sight.entries[samples[(y*8).toInt()*width+(x*8).toInt()].toInt()]
    }

    fun minimum(col: Int,row: Int): Sight {
        if (col<0 || row<0 || col>=width/8 || row>=height/8) return Sight.Hidden
        var level = Sight.Visible.ordinal
        for (y in row*8 until row*8+8) {
            val offset = y*width+col*8
            for (x in offset until offset+8) {
                level = min(level,samples[x].toInt())
                if (level==0) return Sight.Hidden
            }
        }
        return Sight.entries[level]
    }

    fun runs(draw: (Int,Int,Int,Sight) -> Unit) {
        for (y in 0 until height) {
            var start = 0
            val offset = width*y
            while (start<width) {
                val value = samples[offset+start]
                var end = start+1
                while (end<width && samples[offset+end]==value) end++
                draw(start,end,y,Sight.entries[value.toInt()])
                start=end
            }
        }
    }
}
