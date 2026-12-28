package ru.dndshare.client.maps

import kotlin.math.*

/** Orthographic raster. Higher camera-space Z is closer. Store the visible owner for picking. */
class DepthFrame(val width: Int,val height: Int,trackFaces:Boolean=false) {
    init { require(width in 1..4096 && height in 1..4096 && width*height <= 1_600_000) }
    val colors = IntArray(width*height)
    private val depth = FloatArray(width*height) { Float.NEGATIVE_INFINITY }
    private val owners = IntArray(width*height) { -1 }
    private val surface = BooleanArray(width*height)

    private val faces = if (trackFaces) IntArray(width*height) { -1 } else null
    private var decals:IntArray? = null
    var simplifiedTransparency = false
        private set

    fun faceAt(x:Int,y:Int):Int? {
        if (owner(x,y)==null) return null
        return faces?.get(y*width+x)?.takeIf { it>=0 }
    }

    fun decalAt(x:Int,y:Int):Int? {
        if (owner(x,y)==null) return null
        return decals?.get(y*width+x)?.takeIf { it>=0 }
    }

    fun owner(x: Int,y: Int): Int? {
        if (x !in 0 until width || y !in 0 until height) return null
        return owners[y*width+x].takeIf { it >= 0 }
    }

    fun position(x: Int,y: Int,camera: MapCamera): Vertex? {
        if (owner(x,y) == null) return null
        return camera.world(x+.5f,y+.5f,depth[y*width+x])
    }

    private fun over(source: Int,below: Int): Int {
        val opacity = source ushr 24
        val remain = (below ushr 24)*(255-opacity)/255
        if (remain==0) return source
        val alpha = opacity+remain
        fun mix(shift: Int) = (((source ushr shift) and 255)*opacity + ((below ushr shift) and 255)*remain)/alpha
        return (alpha shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    fun triangle(a: Vertex,b: Vertex,c: Vertex,argb: Int,owner: Int,ground: Boolean = false,paint: FacePaint? = null,face:Int = -1) {
        raster(a,b,c,argb,paint,0,height-1) { pixel,z,rgba ->
            depth[pixel] = z
            colors[pixel] = if (paint==null || rgba ushr 24==255) rgba else over(rgba,colors[pixel])
            owners[pixel] = owner
            if (faces!=null) faces[pixel]=face
            surface[pixel] = ground
        }
    }

    private inline fun raster(
        a: Vertex,b: Vertex,c: Vertex,argb: Int,paint: FacePaint?,firstRow: Int,lastRow: Int,
        emit: (Int,Float,Int) -> Unit,
    ) {
        val x0 = max(0,ceil(minOf(a.x,b.x,c.x)-.5f).toInt())
        val y0 = max(firstRow,ceil(minOf(a.y,b.y,c.y)-.5f).toInt())
        val x1 = min(width-1,floor(maxOf(a.x,b.x,c.x)-.5f).toInt())
        val y1 = min(lastRow,floor(maxOf(a.y,b.y,c.y)-.5f).toInt())
        if (x0>x1 || y0>y1) return
        val bx = b.x-a.x
        val by = b.y-a.y
        val cx = c.x-a.x
        val cy = c.y-a.y
        val area = bx*cy-by*cx
        if (!area.isFinite() || abs(area)<.00001f) return
        val du = cy/area
        val dv = -by/area
        val bz = b.z-a.z
        val cz = c.z-a.z
        for (y in y0..y1) {
            val dy = y+.5f-a.y
            var u = ((x0+.5f-a.x)*cy-dy*cx)/area
            var v = (dy*bx-(x0+.5f-a.x)*by)/area
            var pixel = y*width+x0
            for (x in x0..x1) {
                if (u >= -.00002f && v >= -.00002f && u+v <= 1.00002f) {
                    val z = a.z + u*bz + v*cz
                    if (z > depth[pixel]) {
                        val rgba = paint?.sample(argb,u,v) ?: argb
                        if (paint==null || rgba ushr 24!=0) {
                            emit(pixel,z,rgba)
                        }
                    }
                }
                pixel++
                u += du
                v += dv
            }
        }
    }

    /** Call once after all opaque geometry and cutouts. Hidden fragments must
     * never contribute to a public pixel, even underneath a visible layer. */
    fun blend(input: List<TranslucentFace>,camera: MapCamera,mask: FogGrid? = null) {
        if (input.isEmpty()) return
        val rows = min(height,TransparencyStrip.PIXELS/width)
        val strip = TransparencyStrip(rows*width,input)
        val projection = if (mask==null) null else projection(camera)
        fun hidden(pixel: Int,z: Float): Boolean {
            if (projection==null || mask==null) return false
            val x = pixel%width
            val y = pixel/width
            return mask.sight(projection.x(x,y,z),projection.z(x,y,z))==Sight.Hidden
        }
        for (first in 0 until height step rows) {
            val last = min(first+rows,height)-1
            val offset = first*width
            strip.reset()
            for (index in input.indices) {
                val f = input[index]
                if (f.lastRow<first || f.firstRow>last) continue
                raster(f.a,f.b,f.c,f.rgb,f.paint,first,last) { pixel,z,color ->
                    if (!hidden(pixel,z)) strip.add(pixel-offset,z,color,index)
                }
            }
            for (i in 0 until (last-first+1)*width) {
                val n = strip.count(i)
                if (n==0) continue
                val at = i*TransparencyStrip.LAYERS
                val p = offset+i
                var color = if (owners[p]>=0 && hidden(p,depth[p])) 0 else colors[p]
                for (j in at+n-1 downTo at) color = over(strip.colors[j],color)
                val front = input[strip.sources[at]]
                depth[p] = strip.depth[at]
                colors[p] = color
                owners[p] = front.owner
                if (faces!=null) faces[p]=front.face
                surface[p] = front.ground
            }
        }
        simplifiedTransparency = strip.simplified
    }

    private fun projection(camera:MapCamera): Projection {
        val zero = camera.world(.5f,.5f,0f)
        return Projection(zero,camera.world(1.5f,.5f,0f)-zero,
            camera.world(.5f,1.5f,0f)-zero,camera.world(.5f,.5f,1f)-zero)
    }

    /** Colour only. Hidden surfaces, the depth buffer and shadow pass never acquire a second mesh. */
    fun applyDecals(camera:MapCamera,painted:Map<Int,PaintedOwner>) {
        if (painted.isEmpty() || faces==null) return
        val map=projection(camera)
        val hits=IntArray(colors.size) { -1 }
        decals=hits
        require(painted.keys.all { it in 0..65535 })
        val keys=arrayOfNulls<PaintedOwner>((painted.keys.maxOrNull() ?: return)+1)
        for ((key,owner) in painted) keys[key]=owner
        var pixel=0
        for (y in 0 until height) for (x in 0 until width) {
            val p=pixel++
            val id=owners[p]
            if (id !in keys.indices) continue
            val owner=keys[id] ?: continue
            val normal=owner.normals.getOrNull(faces[p]) ?: continue
            val z=depth[p]
            val cx=map.x(x,y,z)
            val cy=map.y(x,y,z)
            val cz=map.z(x,y,z)
            val light=.56f+max(0f,normal.dot(owner.sun))*.75f
            for (layer in owner.layers) {
                val ink=layer.sample(cx,cy,cz,normal,light)
                if (ink==0) continue
                colors[p]=over(ink,colors[p])
                if ((ink ushr 24)>=17) hits[p]=layer.index
            }
        }
    }

    /** Screen-space dilation of visible ink. Do not select or outline
     * transparent texture regions, covered layers or fragments removed by fog. */
    fun decalOutline(index: Int,selected: Boolean,draw: (Int,Int,Int) -> Unit) {
        val hits = decals ?: return
        if (index < 0) return
        val radius = if (selected) 2 else 1
        val mask = BooleanArray(hits.size)
        for (i in hits.indices) {
            if (hits[i]!=index || owners[i]<0) continue
            val x = i%width
            val y = i/width
            val left = max(0,x-radius)
            val right = min(width-1,x+radius)
            for (row in max(0,y-radius)..min(height-1,y+radius)) {
                val start = row*width
                for (p in start+left..start+right) if (hits[p]!=index) mask[p] = true
            }
        }
        for (row in 0 until height) {
            val start = row*width
            var column = 0
            while (column<width) {
                if (!mask[start+column]) { column++;continue }
                val first = column++
                while (column<width && mask[start+column]) column++
                draw(first,column,row)
            }
        }
    }

    /** Both projections are affine. Precompute the basis once, with no objects allocated per pixel. */
    fun finish(camera: MapCamera,grid: Boolean,light: MapCamera? = null,shadow: DepthFrame? = null,
               fog: FogGrid? = null,public: Boolean = false) {
        if (fog==null && (light==null || shadow==null) && (!grid || camera.side<=6f)) return
        val zero = camera.world(.5f,.5f,0f)
        val u = camera.world(1.5f,.5f,0f)
        val v = camera.world(.5f,1.5f,0f)
        val z = camera.world(.5f,.5f,1f)
        val map = Projection(zero,u-zero,v-zero,z-zero)
        fun screen(a: Vertex) = requireNotNull(light).project(a.x,a.z,a.y)
        val sun = if (light == null || shadow == null) null else {
            val p = screen(zero)
            Projection(p,screen(u)-p,screen(v)-p,screen(z)-p)
        }
        val bias = if (light == null) 0f else (.6f/light.side).coerceIn(.006f,.13f)
        val gridSize = camera.side
        val show = grid && gridSize > 6f
        var i = 0
        for (y in 0 until height) for (x in 0 until width) {
            val index = i++
            val id = owners[index]
            if (id < 0 || fog==null && !surface[index]) continue
            val d = depth[index]
            var tint = 1f
            if (surface[index] && sun != null && shadow != null) {
                val sx = sun.x(x,y,d)
                val sy = sun.y(x,y,d)
                val sd = sun.z(x,y,d) + bias
                if (sx >= 0 && sy >= 0 && sx < shadow.width-1 && sy < shadow.height-1) {
                    val column = sx.toInt()
                    val line = sy.toInt()
                    val first = line*shadow.width+column
                    val second = first+shadow.width
                    fun occlusion(at: Int) = if (shadow.owners[at] != id && shadow.depth[at] > sd) 1f else 0f
                    val a = occlusion(first)
                    val b = occlusion(second)
                    val top = a+(occlusion(first+1)-a)*(sx-column)
                    val bottom = b+(occlusion(second+1)-b)*(sx-column)
                    tint -= .38f*(top+(bottom-top)*(sy-line))
                }
            }
            if (surface[index] && show) {
                val px = map.x(x,y,d)
                val py = map.z(x,y,d)
                val line = min(abs(px-round(px)),abs(py-round(py)))*gridSize
                tint += (1f-line).coerceIn(0f,1f)*.38f
            }
            if (fog!=null) {
                val column = map.x(x,y,d)
                val row = map.z(x,y,d)
                when (fog.sight(column,row)) {
                    Sight.Hidden -> if (public) {
                        owners[index] = -1
                        colors[index] = 0
                        continue
                    } else tint *= if ((column+row)*3f-floor((column+row)*3f) < .5f) .26f else .32f
                    Sight.Explored -> tint *= .52f
                    Sight.Visible -> Unit
                }
            }
            if (tint == 1f) continue
            val color = colors[index]
            val r = min(255,(((color ushr 16) and 255)*tint).toInt())
            val g = min(255,(((color ushr 8) and 255)*tint).toInt())
            val b = min(255,((color and 255)*tint).toInt())
            colors[index] = (color and 0xff000000.toInt()) or (r shl 16) or (g shl 8) or b
        }
    }

    private class Projection(val origin: Vertex,val u: Vertex,val v: Vertex,val w: Vertex) {
        fun x(i: Int,j: Int,d: Float) = origin.x + i*u.x + j*v.x + d*w.x
        fun y(i: Int,j: Int,d: Float) = origin.y + i*u.y + j*v.y + d*w.y
        fun z(i: Int,j: Int,d: Float) = origin.z + i*u.z + j*v.z + d*w.z
    }

    fun rgba(): ByteArray {
        val result = ByteArray(colors.size*4)
        for (i in colors.indices) {
            val pixel = colors[i]
            if (pixel==0) continue
            result[i*4] = (pixel ushr 16).toByte()
            result[i*4+1] = (pixel ushr 8).toByte()
            result[i*4+2] = pixel.toByte()
            result[i*4+3] = (pixel ushr 24).toByte()
        }
        return result
    }
}
