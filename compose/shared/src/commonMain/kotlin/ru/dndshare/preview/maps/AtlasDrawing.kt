package ru.dndshare.preview.maps

import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.text.*
import androidx.compose.ui.unit.*
import kotlinx.serialization.json.*
import kotlin.math.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.text

internal class AtlasFrame(size:IntSize,val image:ImageBitmap,zoom:Float,pan:Offset) {
    val bounds=size
    val scale=zoom*min(size.width.toFloat()/image.width,size.height.toFloat()/image.height)
    val pixels=IntSize(max(1,(image.width*scale).roundToInt()),max(1,(image.height*scale).roundToInt()))
    val origin=IntOffset((size.width-pixels.width)/2+pan.x.roundToInt(),(size.height-pixels.height)/2+pan.y.roundToInt())
    fun position(p:JsonObject)=Offset(origin.x+p.decimal("x")*pixels.width,origin.y+p.decimal("y")*pixels.height)
    fun project(p:Waypoint)=Offset(origin.x+p.x/image.width*pixels.width,origin.y+p.y/image.height*pixels.height)
    fun normalized(point:Offset):Offset? {
        val x=(point.x-origin.x)/pixels.width
        val y=(point.y-origin.y)/pixels.height
        return if(x in 0f..1f && y in 0f..1f) Offset(x,y) else null
    }
    fun unit(density:Float)=.64f*min(2.2f,.4f+max(pixels.width,pixels.height)/(1200f*density))*density
}

internal data class AtlasLine(val leg:RouteLeg,val curves:List<RouteCurve>,val tint:Color)
internal data class LegHit(val leg:RouteLeg,val before:String)

internal fun Atlas.lines(active:String?,image:ImageBitmap,drag:String?,at:Offset?,bend:LegHit?,extension:Offset?):List<AtlasLine> {
    val width=image.width.toFloat()
    val height=image.height.toFloat()
    val origin=JsonObject(emptyMap())
    return routes.sortedBy { it.text("id")==active }.flatMap { route ->
        val id=route.text("id")
        val color=route.tint().copy(alpha=if(id==active || active==null) 1f else .75f)
        fun line(leg:RouteLeg,entries:List<JsonObject>,pointer:Offset?):AtlasLine {
            val curves=leg.copy(entries=entries).curves(width,height) { entry ->
                val row=resolve(entry)
                val p=if (entry===origin) pointer else if (row.text("id")==drag) at else null
                Waypoint((p?.x ?: row.decimal("x"))*width,(p?.y ?: row.decimal("y"))*height)
            }
            return AtlasLine(leg,curves,color)
        }
        buildList {
            for (leg in route.legs()) {
                val list=if (bend?.leg?.key==leg.key && at!=null) leg.entries.toMutableList().apply {
                    val index=indexOfFirst { it.text("id")==bend.before }
                    if (index>0) add(index,origin)
                } else leg.entries
                add(line(leg,list,at))
            }
            val tail=route.rows("points").lastOrNull()
            if (id==active && tail!=null && extension!=null) {
                val leg=RouteLeg(id,listOf(tail,origin))
                add(line(leg,leg.entries,extension))
            }
        }
    }
}

internal fun AtlasFrame.segmentAt(lines:List<AtlasLine>,point:Offset,threshold:Float):LegHit? {
    var best=threshold*threshold
    var found:LegHit?=null
    for (line in lines) for (curve in line.curves) {
        var a=project(curve.a)
        val b=project(curve.b)
        val p=project(curve.first)
        val q=project(curve.second)
        if (point.x !in minOf(a.x,b.x,p.x,q.x)-threshold..maxOf(a.x,b.x,p.x,q.x)+threshold ||
            point.y !in minOf(a.y,b.y,p.y,q.y)-threshold..maxOf(a.y,b.y,p.y,q.y)+threshold) continue
        val steps=ceil(((a-p).getDistance()+(p-q).getDistance()+(q-b).getDistance())/threshold).toInt().coerceIn(12,128)
        for (i in 1..steps) {
            val next=project(curve.at(i.toFloat()/steps))
            val delta=next-a
            val offset=point-a
            val t=((delta.x*offset.x+delta.y*offset.y)/delta.getDistanceSquared().coerceAtLeast(.0001f)).coerceIn(0f,1f)
            val distance=(offset-delta*t).getDistanceSquared()
            if(distance<=best) { best=distance;found=LegHit(line.leg,curve.before) }
            a=next
        }
    }
    return found
}

internal fun DrawScope.drawAtlas(frame:AtlasFrame,lines:List<AtlasLine>,markers:List<AtlasMarker>,
    selected:RouteLeg?,drag:String?,at:Offset?,labels:TextMeasurer,style:TextStyle,active:String?,markerUnit:Float?=null) {
    drawImage(frame.image,dstOffset=frame.origin,dstSize=frame.pixels,filterQuality=FilterQuality.Medium)
    val unit=frame.unit(density)
    val mark=max(.64f*density,markerUnit ?: unit)
    val dark=Color(0xff0d1119)
    val dash=PathEffect.dashPathEffect(floatArrayOf(8*unit,12*unit))
    for (line in lines) {
        val path=Path()
        val start=frame.project(line.curves.first().a)
        path.moveTo(start.x,start.y)
        for (curve in line.curves) {
            val a=frame.project(curve.first)
            val b=frame.project(curve.second)
            val end=frame.project(curve.b)
            path.cubicTo(a.x,a.y,b.x,b.y,end.x,end.y)
        }
        if (line.leg.key==selected?.key) drawPath(path,line.tint.copy(alpha=.32f),style=Stroke(14*unit,cap=StrokeCap.Round))
        drawPath(path,dark,style=Stroke(8*unit,cap=StrokeCap.Round,pathEffect=dash))
        drawPath(path,line.tint,style=Stroke(4*unit,cap=StrokeCap.Round,pathEffect=dash))
        if (line.leg.key==selected?.key) for (curve in line.curves.dropLast(1)) {
            val p=frame.project(curve.b)
            drawCircle(dark,8*mark,p)
            drawCircle(Color.White,5*mark,p)
        }
    }
    for (marker in markers) {
        val row=marker.point
        val p=if (row.text("id")==drag && at!=null)
            Offset(frame.origin.x+at.x*frame.pixels.width,frame.origin.y+at.y*frame.pixels.height)
            else frame.position(row)
        if (p.x !in -64.dp.toPx()..size.width+64.dp.toPx() || p.y !in -64.dp.toPx()..size.height+64.dp.toPx()) continue
        val radius=if (marker.route.text("id")==active) 17*mark else 14*mark
        val color=marker.route.tint()
        val name=if (marker.numbers.size<=2) marker.numbers.joinToString("·") else marker.numbers.last().toString()+"↻"
        val text=labels.measure(name,style=style)
        val half=max(radius,text.size.width/2f+5*mark)
        for ((inset,tint) in listOf(2*mark to dark,0f to color,-3*mark to dark)) {
            drawRoundRect(tint,p-Offset(half+inset,radius+inset),Size((half+inset)*2,(radius+inset)*2),CornerRadius(radius+inset))
        }
        drawText(text,topLeft=p-Offset(text.size.width/2f,text.size.height/2f))
        if (marker.last) {
            val pole=p-Offset(half*.78f,radius*.65f)
            val top=pole-Offset(0f,20*mark)
            drawLine(dark,pole,top,5*mark)
            drawLine(color,pole,top,2*mark)
            val flag=Path().apply { moveTo(top.x,top.y);lineTo(top.x+15*mark,top.y+6*mark);lineTo(top.x,top.y+11*mark);close() }
            drawPath(flag,dark,style=Stroke(4*mark))
            drawPath(flag,color)
        }
    }
}
