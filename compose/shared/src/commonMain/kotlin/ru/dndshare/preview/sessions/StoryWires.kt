package ru.dndshare.preview.sessions

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlin.math.*
import ru.dndshare.data.*
import ru.sylvieshare.ui.*

/** Canvas, drag preview and hit testing all use the same cubic. Coordinates are viewport pixels. */
internal data class StoryCurve(val start:Offset,val a:Offset,val b:Offset,val end:Offset) {
    fun point(t:Float):Offset {
        val u=1f-t
        return start*(u*u*u)+a*(3f*u*u*t)+b*(3f*u*t*t)+end*(t*t*t)
    }

    fun nearest(point:Offset):Pair<Float,Float> {
        var prev=start
        var distance=Float.POSITIVE_INFINITY
        var time=0f
        for (i in 1..28) {
            val next=this.point(i/28f)
            val delta=next-prev
            val v=point-prev
            val fraction=((v.x*delta.x+v.y*delta.y)/delta.getDistanceSquared().coerceAtLeast(.001f)).coerceIn(0f,1f)
            val d=(prev+delta*fraction-point).getDistanceSquared()
            if (d<distance) { distance=d;time=(i-1+fraction)/28f }
            prev=next
        }
        return time to sqrt(distance)
    }
}

internal fun storyCurve(from:Rect,to:Rect):StoryCurve {
    val delta=to.center-from.center
    val horizontal=abs(delta.x)*(from.height+to.height)>=abs(delta.y)*(from.width+to.width)
    val direction=if (horizontal) Offset(if (delta.x<0) -1f else 1f,0f)
        else Offset(0f,if (delta.y<0) -1f else 1f)
    val start=from.center+direction*(if (horizontal) from.width/2 else from.height/2)
    val end=to.center-direction*(if (horizontal) to.width/2 else to.height/2)
    val arm=direction*((if (horizontal) abs(end.x-start.x) else abs(end.y-start.y))*.46f).coerceAtLeast(1f)
    return StoryCurve(start,start+arm,end-arm,end)
}

internal fun DrawScope.drawStoryCurve(curve:StoryCurve,tint:Color,both:Boolean) {
    val (start,a,b,end)=curve
    val stroke=2.dp.toPx()
    drawPath(Path().apply {
        moveTo(start.x,start.y)
        cubicTo(a.x,a.y,b.x,b.y,end.x,end.y)
    },tint,style=Stroke(stroke,cap=StrokeCap.Round))
    fun head(tip:Offset,control:Offset) {
        val dir=(tip-control)/(tip-control).getDistance().coerceAtLeast(.001f)
        val wing=Offset(dir.y,-dir.x)
        val len=minOf(9.dp.toPx(),(end-start).getDistance()*.45f)
        for (side in listOf(-1f,1f)) drawLine(tint,tip,tip-dir*len+wing*(side*len*.6f),stroke,cap=StrokeCap.Round)
    }
    head(end,b)
    if (both) head(start,a)
}

internal data class StoryWire(val fixed:Long,val pointer:Offset,val replacing:StoryLink?=null,val sourceEnd:Boolean=false) {
    fun target(cards:Map<Long,Rect>)=cards.entries.firstOrNull { it.key!=fixed && pointer in it.value }?.key
    fun draft(cards:Map<Long,Rect>):StoryLink? {
        val target=target(cards) ?: return null
        return StoryLink(replacing?.id,if (sourceEnd) target else fixed,if (sourceEnd) fixed else target,
            replacing?.label.orEmpty(),replacing?.both==true).takeUnless { it==replacing }
    }
    fun curve(cards:Map<Long,Rect>):StoryCurve? {
        val anchor=cards[fixed] ?: return null
        val aimed=cards[target(cards)] ?: Rect(pointer,Size.Zero)
        return if (sourceEnd) storyCurve(aimed,anchor) else storyCurve(anchor,aimed)
    }
}

internal fun Modifier.storyEdges(curves:Map<StoryLink,StoryCurve>,epoch:Int,enabled:Boolean,
                                 preview:(StoryWire?)->Unit,commit:(StoryWire)->Unit,open:(StoryLink)->Unit):Modifier =
    pointerInput(curves,epoch,enabled) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            val down=awaitFirstDown()
            val nearest=curves.map { (edge,curve) -> edge to curve.nearest(down.position) }
                .minByOrNull { it.second.second } ?: return@awaitEachGesture
            if (nearest.second.second>13.dp.toPx()) return@awaitEachGesture
            val edge=nearest.first
            val from=nearest.second.first<.5f
            down.consume()
            var gesture:StoryWire?=null
            try {
                val complete=drag(down.id) { change ->
                    if ((change.position-down.position).getDistance()>5.dp.toPx() || gesture!=null) {
                        change.consume()
                        gesture=StoryWire(if (from) edge.to else edge.from,change.position,edge,from)
                        preview(gesture)
                    }
                }
                if (complete) gesture?.let(commit) ?: open(edge)
            } finally { preview(null) }
        }
    }

internal data class StoryPort(val origin:Offset, val size:Dp, val headerInset:Dp)

internal fun storyPort(card:Rect, density:Float, blockScale:Float?):StoryPort {
    val size=if (card.width<160f*density) 22.dp else 28.dp
    val diameter=size.value*density
    if(blockScale==null) return StoryPort(
        Offset(card.right-diameter-3f*density,card.center.y-diameter/2f),size,0.dp)
    // Keep the handle in the title strip, clear of dialogue and reward text.
    // The card scales in world units, but the touch handle stays in screen dp.
    val y=card.top+max(density,30f*blockScale*density-diameter/2f)
    val x=card.right-diameter-12f*density
    val inset=((size.value+16f)/blockScale-12f).coerceAtLeast(0f)
    return StoryPort(Offset(x,y),size,inset.dp)
}

@Composable
internal fun LinkPort(id:Long,name:String,port:StoryPort,epoch:Int,
                      preview:(StoryWire?)->Unit,commit:(StoryWire)->Unit,inspect:()->Unit) {
    val (origin,size)=port
    val currentCommit by rememberUpdatedState(commit)
    Box(Modifier.offset { IntOffset(origin.x.roundToInt(),origin.y.roundToInt()) }.size(size)
        .background(Share.colors.popup,CircleShape).border(1.dp,Share.colors.highlight.copy(alpha=.65f),CircleShape)
        .pointerHoverIcon(PointerIcon.Hand)
        .semantics { contentDescription="Создать связь · "+name;onClick { inspect();true } }
        .pointerInput(id,origin,epoch) {
            awaitEachGesture {
                val down=awaitFirstDown()
                down.consume()
                var wire:StoryWire?=null
                try {
                    val complete=drag(down.id) { change ->
                        change.consume()
                        wire=StoryWire(id,origin+change.position)
                        preview(wire)
                    }
                    if (complete) wire?.let(currentCommit) ?: inspect()
                } finally { preview(null) }
            }
        },contentAlignment=androidx.compose.ui.Alignment.Center) {
        Text("+",color=Share.colors.highlight,fontSize=15.sp,lineHeight=16.sp)
    }
}

@Composable
internal fun EdgeLabel(edge:StoryLink,curve:StoryCurve,open:()->Unit) {
    if (edge.label.isBlank()) return
    val middle=curve.point(.5f)
    Box(Modifier.offset { IntOffset(middle.x.roundToInt(),middle.y.roundToInt()) }
        .wrapContentSize(unbounded=true).widthIn(max=144.dp).graphicsLayer {
            translationX=-size.width/2;translationY=-size.height/2
        }.background(Share.colors.popup,MaterialTheme.shapes.small).clickable(onClick=open).padding(6.dp,3.dp)) {
        Text(edge.label,color=Share.colors.highlight,fontSize=12.sp,lineHeight=15.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
    }
}
