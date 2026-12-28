package ru.dndshare.preview.maps

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import kotlin.math.*
import ru.dndshare.client.maps.*

internal expect fun DepthFrame.texture(): ImageBitmap

internal class RenderedScene(
    val camera: MapCamera,val frame: DepthFrame,val image: ImageBitmap,
) {
    fun surface(point:Offset,source:MapCamera,scene:Scene):DecalHit? {
        val x=floor(point.x*frame.width/source.viewWidth).toInt()
        val y=floor(point.y*frame.height/source.viewHeight).toInt()
        val piece=scene.pieces.getOrNull(frame.owner(x,y) ?: return null) ?: return null
        val model=piece.frame ?: return null
        val normal=piece.normals.getOrNull(frame.faceAt(x,y) ?: return null) ?: return null
        val world=frame.position(x,y,camera) ?: return null
        return DecalHit(piece.anchor,model.local(world),model.localNormal(normal))
    }

    fun pick(point: Offset,scaleX: Float,scaleY: Float,scene: Scene): GridCell? {
        val x = floor(point.x*scaleX).toInt()
        val y = floor(point.y*scaleY).toInt()
        val owner = frame.owner(x,y) ?: return null
        val piece = scene.pieces.getOrNull(owner) ?: return null
        if (piece.key == "objects") return GridCell(floor(piece.centerX).toInt(),floor(piece.centerY).toInt())
        val location = frame.position(x,y,camera) ?: return null
        return GridCell(floor(location.x).toInt().coerceIn(piece.x.toInt(),(piece.x+piece.width).toInt()-1),
            floor(location.z).toInt().coerceIn(piece.y.toInt(),(piece.y+piece.height).toInt()-1))
    }
}

internal class BoxColors(tint:Color) {
    val top=tint.toArgb()
    val north=tint.brightness(.65f).toArgb()
    val east=tint.brightness(.57f).toArgb()
    val south=tint.brightness(.74f).toArgb()
    val west=tint.brightness(.51f).toArgb()
}
private val shadowColors=BoxColors(Color.Black)

private fun DepthFrame.drawBox(camera: MapCamera,p: Piece,colors:BoxColors,id: Int) {
    val x = p.x
    val y = p.y
    val r = x + p.width
    val b = y + p.height
    val tl = camera.project(x,y,p.top)
    val tr = camera.project(r,y,p.top)
    val br = camera.project(r,b,p.top)
    val bl = camera.project(x,b,p.top)
    val l = camera.project(x,y,p.base)
    val t = camera.project(r,y,p.base)
    val q = camera.project(r,b,p.base)
    val s = camera.project(x,b,p.base)
    fun quad(a: Vertex,b: Vertex,c: Vertex,d: Vertex,argb: Int,top: Boolean = false) {
        triangle(a,b,c,argb,id,top)
        triangle(c,d,a,argb,id,top)
    }
    quad(tl,tr,br,bl,colors.top,p.key == "tiles")
    if (tl.x>tr.x) quad(tl,tr,t,l,colors.north)
    if (tr.x>br.x) quad(tr,br,q,t,colors.east)
    if (br.x>bl.x) quad(br,bl,s,q,colors.south)
    if (bl.x>tl.x) quad(bl,tl,l,s,colors.west)
}

/** Limit transient storage even on high-density phones. Static views reuse the same color/depth buffers. */
internal fun renderScene(scene: Scene,source: MapCamera,moving: Boolean,grid: Boolean,shadow: Shadows?,
                         fog: FogGrid? = null,public: Boolean = false,
                         layers:Map<Int,PaintedOwner> = emptyMap(),picking:Boolean=false): RenderedScene {
    val limit = if (moving) 225000f else 1050000f
    val ratio = minOf(1f, 3072f/max(source.viewWidth,source.viewHeight),
        sqrt(limit/(source.viewWidth*source.viewHeight)))
    val width = (source.viewWidth*ratio).roundToInt().coerceAtLeast(1)
    val height = (source.viewHeight*ratio).roundToInt().coerceAtLeast(1)
    val camera = source.copy(viewWidth=width.toFloat(),viewHeight=height.toFloat(),panX=source.panX*ratio,panY=source.panY*ratio,
        fitMargin=source.fitMargin*ratio, table=source.table?.let { it.copy(cell=it.cell*ratio) })
    val frame = raster(scene,camera,width,height,false,picking || layers.isNotEmpty(),if (public) fog else null)
    frame.applyDecals(camera,layers)
    frame.finish(camera,grid,shadow?.camera,shadow?.frame,fog,public)
    return RenderedScene(camera,frame,frame.texture())
}

internal data class Shadows(val camera: MapCamera,val frame: DepthFrame)

internal fun shadowMap(scene: Scene,width: Int,height: Int): Shadows? {
    if (!scene.lighting || scene.sun.y <= .001f || scene.pieces.isEmpty()) return null
    val n = (max(width,height)*44).coerceIn(384,850)
    val angle = atan2(scene.sun.x,scene.sun.z)*180f/PI.toFloat()
    val pitch = asin(scene.sun.y.coerceIn(0f,1f))*180f/PI.toFloat()
    val camera = MapCamera(width,height,n.toFloat(),n.toFloat(),.95f,0f,0f,angle,pitch)
    return Shadows(camera,raster(scene,camera,n,n,true))
}

private fun raster(scene: Scene,camera: MapCamera,width: Int,height: Int,shadow: Boolean,track:Boolean=false,
                   mask:FogGrid?=null): DepthFrame {
    val frame = DepthFrame(width,height,track)
    val transparent = mutableListOf<TranslucentFace>()
    val environment=MapSunlight(scene.sun,camera.toEye,scene.lighting)
    fun project(v: Vertex) = camera.project(v.x,v.z,v.y)
    for ((id,p) in scene.pieces.withIndex()) {
        val center = camera.project(p.centerX,p.centerY,p.base)
        val r = (p.width+p.height+p.top-p.base+2f)*camera.side
        if (center.x < -r || center.y < -r || center.x > width+r || center.y > height+r) continue
        if (p.mesh == null) {
            frame.drawBox(camera,p,if(shadow) shadowColors else requireNotNull(scene.boxColors[id]),id)
            continue
        }
        val lit=if (shadow) null else scene.litFaces[id]
        for ((faceId,face) in p.mesh.withIndex()) {
            val a = project(face.a)
            val b = project(face.b)
            val c = project(face.c)
            val paint = face.paint
            val material = paint?.material
            if (material?.doubleSided!=true && (b.x-a.x)*(c.y-a.y)-(b.y-a.y)*(c.x-a.x) >= 0f) continue
            if (shadow) {
                if (material?.alphaMode!=AlphaMode.Blend)
                    frame.triangle(a,b,c,0,id,paint=paint?.takeIf { it.material.alphaMode==AlphaMode.Mask })
                continue
            }
            val normal=p.normals[faceId]
            val prepared=lit?.get(faceId) ?: paint
            var litPaint=prepared
            val base=face.rgb or 0xff000000.toInt()
            val color=if (material?.unlit==true) base else {
                val diffuse=if (scene.lighting && scene.lamps.isNotEmpty())
                    lerp(Color(base),scene.tints[id],.24f).toArgb() else base
                val surface=SurfaceLight(environment,normal,diffuse,material)
                if (prepared!=null && (prepared.material.texture!=null || prepared.light!=null || prepared.channels!=null || prepared.shading!=null)) {
                    litPaint=prepared.copy(surface=surface)
                    diffuse
                } else surface.colour() or 0xff000000.toInt()
            }
            val top = p.key == "tiles" && normal.y > .45f
            if (litPaint!=null && litPaint.material.alphaMode==AlphaMode.Blend)
                transparent += TranslucentFace(a,b,c,color,id,top,litPaint,faceId)
            else frame.triangle(a,b,c,color,id,top,litPaint,faceId)
        }
    }
    frame.blend(transparent,camera,mask)
    return frame
}
