package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import kotlin.math.*

/** Positions use grid units. Cell size uses logical screen pixels, independent of render resolution. */
data class TableCamera(val fit:Boolean=true,val x:Float=0f,val y:Float=0f,
    val cellPixels:Float=48f,val rotation:Int=0) {
    init {
        require(x in -160f..320f && y in -160f..320f && cellPixels in 8f..400f)
        require(rotation in 0..270 && rotation%90==0)
    }
    fun json()=buildJsonObject {
        put("fit",fit);put("x",x);put("y",y);put("cellPixels",cellPixels);put("rotation",rotation)
    }
    fun calibrated(desired:Float,measured:Float):TableCamera {
        require(desired in 10f..100f && measured in 5f..200f)
        return copy(fit=false,cellPixels=(cellPixels*desired/measured).coerceIn(8f,400f))
    }
    fun frame(columns:Int,rows:Int,width:Float,height:Float,density:Float):TableFrame {
        val swapped=rotation%180!=0
        val available=min((width-40f*density)/(if (swapped) rows else columns),
            (height-40f*density)/(if (swapped) columns else rows))
        return TableFrame(if (fit) columns/2f else x,if (fit) rows/2f else y,
            if (fit) available.coerceAtLeast(.5f*density) else cellPixels*density,rotation)
    }
    companion object {
        fun read(data:JsonObject,columns:Int,rows:Int):TableCamera {
            val centerX=columns/2f
            val centerY=rows/2f
            return TableCamera(data["fit"]!=JsonPrimitive(false),
                data.decimal("x",centerX).coerceIn(-160f,320f),data.decimal("y",centerY).coerceIn(-160f,320f),
                data.decimal("cellPixels",48f).coerceIn(8f,400f),
                data.decimal("rotation").takeIf { it in 0f..270f && it%90f==0f }?.toInt() ?: 0)
        }
    }
}

data class TableFrame(val x:Float,val y:Float,val cell:Float,val rotation:Int)
