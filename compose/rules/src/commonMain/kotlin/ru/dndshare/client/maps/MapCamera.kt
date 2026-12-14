package ru.dndshare.client.maps

import kotlin.math.*

data class MapCamera(
    val width: Int, val height: Int, val viewWidth: Float, val viewHeight: Float, val zoom: Float,
    val panX: Float, val panY: Float, val angle: Float, val pitch: Float,
) {
    private val yaw = angle * PI.toFloat() / 180
    private val tilt = pitch.coerceIn(18f, 90f) * PI.toFloat() / 180
    private val c = cos(yaw)
    private val s = sin(yaw)
    private val up = sin(tilt)
    private val depth = cos(tilt).coerceAtLeast(0f)
    val side = min(viewWidth / (abs(c)*width + abs(s)*height),
        viewHeight / ((abs(s)*width + abs(c)*height) * up + depth * 2)) * .90f * zoom
    private val originX = viewWidth / 2 + panX
    private val originY = viewHeight / 2 + panY + side * depth * .6f

    fun project(x: Float, y: Float, elevation: Float = 0f): Vertex {
        val u = x - width / 2f
        val v = y - height / 2f
        val along = u*s + v*c
        return Vertex(originX + (u*c - v*s) * side, originY + (along * up - elevation * depth) * side,
            along * depth + elevation * up)
    }

    /** Reconstruct the model coordinate from the actual visible fragment instead of a horizontal plane. */
    fun world(x: Float,y: Float,z: Float): Vertex {
        val u = (x-originX)/side
        val v = (y-originY)/side
        val along = v*up+z*depth
        return Vertex(width/2f+u*c+along*s,z*up-v*depth,height/2f-u*s+along*c)
    }

    fun cell(x: Float, y: Float, elevation: Float = 0f): GridCell? {
        if (side <= 0f || !side.isFinite()) return null
        val u = (x - originX) / side
        val v = ((y - originY) / side + elevation * depth) / up
        val col = floor(width / 2f + u*c + v*s).toInt()
        val row = floor(height / 2f - u*s + v*c).toInt()
        return if (col in 0 until width && row in 0 until height) GridCell(col, row) else null
    }
}
