package ru.dndshare.client.maps

import kotlinx.serialization.json.JsonObject
import ru.dndshare.client.model.text
import kotlin.math.*

data class RouteLeg(val route:String,val entries:List<JsonObject>) {
    val start=entries.first().text("id")
    val end=entries.last().text("id")
    val key=Triple(route,start,end)
}

fun JsonObject.legs():List<RouteLeg> {
    val points=rows("points")
    return buildList {
        var start=0
        for (end in 1 until points.size) if (!points[end].flag("control")) {
            add(RouteLeg(text("id"),points.subList(start,end+1)))
            start=end
        }
    }
}

data class Waypoint(val x:Float,val y:Float)
data class RouteCurve(val a:Waypoint,val first:Waypoint,val second:Waypoint,val b:Waypoint,val before:String) {
    fun at(t:Float):Waypoint {
        val u=1f-t
        fun mix(a:Float,c:Float,d:Float,b:Float)=u*u*u*a+3*u*u*t*c+3*u*t*t*d+t*t*t*b
        return Waypoint(mix(a.x,first.x,second.x,b.x),mix(a.y,first.y,second.y,b.y))
    }
}

/** Geometry is in source image pixels. Zoom changes neither the bend cap nor adjacent legs. */
fun RouteLeg.curves(width:Float,height:Float,position:(JsonObject)->Waypoint):List<RouteCurve> {
    val points=entries.map(position)
    fun bounded(x:Float,y:Float)=Waypoint(x.coerceIn(0f,width),y.coerceIn(0f,height))
    return (0 until points.lastIndex).map { i ->
        val a=points[i]
        val b=points[i+1]
        val first:Waypoint
        val second:Waypoint
        if (points.size==2) {
            val dx=b.x-a.x
            val dy=b.y-a.y
            val scale=min(.16f,90f/hypot(dx,dy).coerceAtLeast(.001f))
            first=bounded(a.x+dx/3-dy*scale,a.y+dy/3+dx*scale)
            second=bounded(a.x+2*dx/3-dy*scale,a.y+2*dy/3+dx*scale)
        } else {
            val prev=points.getOrElse(i-1) { a }
            val next=points.getOrElse(i+2) { b }
            first=bounded(a.x+(b.x-prev.x)/6,a.y+(b.y-prev.y)/6)
            second=bounded(b.x-(next.x-a.x)/6,b.y-(next.y-a.y)/6)
        }
        RouteCurve(a,first,second,b,entries[i+1].text("id"))
    }
}

data class AtlasMarker(val route:JsonObject,val visit:JsonObject,val point:JsonObject,
                       val numbers:List<Int>,val last:Boolean)

fun Atlas.markers(active:String?):List<AtlasMarker> {
    data class Visit(val route:JsonObject,val entry:JsonObject,val number:Int,val last:Boolean)
    val groups=linkedMapOf<String,MutableList<Visit>>()
    for (route in routes) {
        val stops=route.rows("points").filterNot { it.flag("control") }
        for ((i,entry) in stops.withIndex()) {
            val id=resolve(entry).text("id")
            groups.getOrPut(id) { mutableListOf() }.add(Visit(route,entry,i+1,i==stops.lastIndex))
        }
    }
    return groups.values.map { group ->
        val route=group.firstOrNull { it.route.text("id")==active }?.route ?: group.first().route
        val local=group.filter { it.route===route }
        val visit=local.last()
        AtlasMarker(route,visit.entry,resolve(visit.entry),local.map { it.number },
            visit.last && (active==null || route.text("id")==active))
    }
}
