package ru.dndshare.client.maps

import kotlin.math.*

data class MapCamera(
    val width: Int, val height: Int, val viewWidth: Float, val viewHeight: Float, val zoom: Float,
    val panX: Float, val panY: Float, val angle: Float, val pitch: Float,
    val pose: SceneView? = null,
    val fitMargin: Float=0f,val sceneHeight: Float=1f,val table:TableFrame?=null,
) {
    private val yaw = (table?.rotation?.toFloat() ?: angle) * PI.toFloat() / 180
    private val tilt = (if (table!=null) 90f else pitch).coerceIn(18f, 90f) * PI.toFloat() / 180
    private val c = cos(yaw)
    private val s = sin(yaw)
    private val up = sin(tilt)
    private val depth = cos(tilt).coerceAtLeast(0f)
    val side = table?.cell ?: if (pose!=null) min(viewWidth,viewHeight*pose.aspect)*zoom/pose.width
        else if (fitMargin>0f) min(
            (viewWidth-fitMargin).coerceAtLeast(0f)/(abs(c)*width+abs(s)*height),
            (viewHeight-fitMargin).coerceAtLeast(0f)/((abs(s)*width+abs(c)*height)*up+depth*2*max(1f,sceneHeight))
        ).coerceAtLeast(if(viewWidth>0f && viewHeight>0f) .5f else 0f)*zoom
        else min(viewWidth / (abs(c)*width + abs(s)*height),
            viewHeight / ((abs(s)*width + abs(c)*height) * up + depth * 2)) * .90f * zoom
    private val originX = viewWidth / 2 + panX
    private val originY = viewHeight / 2 + panY + if (pose==null && fitMargin==0f) side * depth * .6f else 0f
    private val axisX = pose?.right ?: Vertex(c,0f,-s)
    private val axisY = pose?.down ?: Vertex(s*up,-depth,c*up)
    private val axisZ = pose?.eye ?: Vertex(s*depth,up,c*depth)
    val toEye get()=axisZ
    private val center = table?.let { Vertex(it.x,0f,it.y) } ?: pose?.target ?: Vertex(width/2f,0f,height/2f)

    fun capture(): SceneView? {
        if (side<=0 || viewWidth<=0 || viewHeight<=0) return null
        if (pose!=null && zoom==1f && panX==0f && panY==0f) return pose
        val point = world(viewWidth/2,viewHeight/2,0f)
        return runCatching {
            SceneView(point + axisZ*100f,point,axisY*(-1f),
                (pose?.let { it.width/zoom } ?: (viewWidth/side)).coerceIn(.25f,2000f),
                pose?.aspect ?: (viewWidth/viewHeight).coerceIn(.25f,4f))
        }.getOrNull()
    }

    fun project(x: Float, y: Float, elevation: Float = 0f): Vertex {
        val u = x-center.x
        val v = elevation-center.y
        val w = y-center.z
        return Vertex(originX+(u*axisX.x+v*axisX.y+w*axisX.z)*side,
            originY+(u*axisY.x+v*axisY.y+w*axisY.z)*side,u*axisZ.x+v*axisZ.y+w*axisZ.z)
    }

    /** Reconstruct the model coordinate from the actual visible fragment instead of a horizontal plane. */
    fun world(x: Float,y: Float,z: Float): Vertex {
        val u = (x-originX)/side
        val v = (y-originY)/side
        return Vertex(center.x + u*axisX.x + v*axisY.x + z*axisZ.x,
            center.y + u*axisX.y + v*axisY.y + z*axisZ.y,
            center.z + u*axisX.z + v*axisY.z + z*axisZ.z)
    }

    fun cell(x: Float, y: Float, elevation: Float = 0f): GridCell? {
        if (side <= 0f || !side.isFinite()) return null
        if (abs(axisZ.y)<.00001f) return null
        val point = world(x,y,0f)
        val ground = point + axisZ*((elevation-point.y)/axisZ.y)
        val col = floor(ground.x).toInt()
        val row = floor(ground.z).toInt()
        return if (col in 0 until width && row in 0 until height) GridCell(col, row) else null
    }
}
