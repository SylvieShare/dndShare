package ru.dndshare.preview.maps

import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import kotlinx.serialization.json.*
import kotlin.math.*
import ru.dndshare.client.maps.*

internal fun Vertex.screen() = Offset(x, y)

private fun MapCamera.project(v: Vertex) = project(v.x, v.z, v.y)

private fun Color.brightness(f: Float) = Color((red*f).coerceIn(0f,1f),
    (green*f).coerceIn(0f,1f), (blue*f).coerceIn(0f,1f), alpha)

private fun DrawScope.polygon(path: Path, tint: Color, a: Vertex, b: Vertex, c: Vertex, d: Vertex? = null,
                              outline: Color? = null) {
    path.reset()
    path.moveTo(a.x, a.y)
    path.lineTo(b.x, b.y)
    path.lineTo(c.x, c.y)
    if (d != null) path.lineTo(d.x, d.y)
    path.close()
    drawPath(path, tint)
    if (outline != null) drawPath(path, outline, style = Stroke(width = 1f))
}

private fun Scene.lit(piece: Piece): Color {
    var color = piece.color
    if (!lighting) return color
    color = color.brightness(.45f + sun.y * .62f)
    for (light in lamps.take(32)) {
        val x = piece.centerX - light.decimal("x")
        val y = piece.centerY - light.decimal("y")
        val radius = light.decimal("radius", 1f)
        if (x*x + y*y >= radius*radius) continue
        val power = light.decimal("intensity") * (1f - sqrt(x*x + y*y) / radius)
        color = lerp(color, light.tint(), (power / 8f).coerceIn(0f, .8f))
    }
    return color
}

private fun DrawScope.block(path: Path, piece: Piece, camera: MapCamera, color: Color, threeD: Boolean) {
    val h = if (threeD) piece.top else 0f
    val x = piece.x
    val y = piece.y
    val r = x + piece.width
    val b = y + piece.height
    val p = camera.project(x, y, h)
    val q = camera.project(r, y, h)
    val s = camera.project(r, b, h)
    val t = camera.project(x, b, h)
    if (threeD) {
        val drop = camera.project(x, y, piece.base).y - p.y
        fun side(a: Vertex, z: Vertex, shade: Float) {
            if (a.x <= z.x) return
            polygon(path, color.brightness(shade), a, z, z.copy(y = z.y + drop), a.copy(y = a.y + drop))
        }
        side(p, q, .65f)
        side(q, s, .57f)
        side(s, t, .74f)
        side(t, p, .51f)
    }
    polygon(path, color, p, q, s, t, Color.Black.copy(alpha = .24f))
}

private class Projected(val a: Vertex, val b: Vertex, val c: Vertex, val color: Color) {
    val depth = (a.z + b.z + c.z) / 3
}

internal fun DrawScope.drawScene(scene: Scene, camera: MapCamera, threeD: Boolean, grid: Boolean, focus: GridCell?) {
    val path = Path()
    val scale = camera.side
    val w = camera.width.toFloat()
    val h = camera.height.toFloat()
    val a = camera.project(0f, 0f)
    val b = camera.project(w, 0f)
    val c = camera.project(w, h)
    val d = camera.project(0f, h)
    polygon(path, Color(0xff28272f), a, b, c, d, Color(0xff625d73))
    fun gridLines() {
        if (scale < 5f || !grid) return
        val gridColor = Color(0x33e5dffb)
        for (x in 1 until camera.width) drawLine(gridColor, camera.project(x.toFloat(),0f).screen(),
            camera.project(x.toFloat(),h).screen())
        for (y in 1 until camera.height) drawLine(gridColor, camera.project(0f,y.toFloat()).screen(),
            camera.project(w,y.toFloat()).screen())
    }
    if (threeD) gridLines()
    val pieces = if (threeD) scene.pieces.sortedBy { camera.project(it.centerX, it.centerY, it.base).z } else scene.pieces
    val triangles = mutableListOf<Projected>()
    for (p in pieces) {
        val center = camera.project(p.centerX, p.centerY, p.base)
        val r = (p.width + p.height + p.top - p.base + 2f) * scale
        if (center.x < -r || center.y < -r || center.x > size.width + r || center.y > size.height + r) continue
        val tint = scene.lit(p)
        if (threeD && p.mesh != null) {
            if (p.key == "objects") drawOval(Color(0x66000000), center.screen() - Offset(scale*.4f,scale*.17f),
                Size(scale*.8f,scale*.36f))
            for (face in p.mesh) {
                val u = camera.project(face.a)
                val v = camera.project(face.b)
                val t = camera.project(face.c)
                if ((v.x - u.x)*(t.y - u.y) - (v.y - u.y)*(t.x - u.x) >= 0f) continue
                val normal = (face.b - face.a).cross(face.c - face.a).unit()
                val power = .56f + max(0f, normal.dot(scene.sun))*.75f
                val color = Color(face.rgb or 0xff000000.toInt()).brightness(power)
                triangles += Projected(u, v, t, color)
            }
        } else if (p.key == "objects" && !threeD) {
            drawCircle(tint, p.width * scale / 2f, camera.project(p.centerX, p.centerY).screen())
        } else block(path, p, camera, tint, threeD)
    }
    for (t in triangles.sortedBy { it.depth }) polygon(path, t.color, t.a, t.b, t.c)
    if (!threeD) gridLines()
    for (lamp in scene.lamps) {
        if (!lamp.flag("showMarker")) continue
        val location = camera.project(lamp.decimal("x"), lamp.decimal("y"),
            if (threeD) lamp.decimal("elevation") + lamp.decimal("height") else 0f).screen()
        val color = lamp.tint()
        if (scene.lighting) {
            val radius = scale * lamp.decimal("radius", 1f).coerceIn(.25f, 8f)
            drawCircle(Brush.radialGradient(listOf(color.copy(alpha = .32f), Color.Transparent), location, radius),
                radius, location)
        }
        drawCircle(color, max(3f, scale*.14f), location)
    }
    for (token in scene.markers) {
        val center = camera.project(token.decimal("x"), token.decimal("y"), if (threeD) .45f else 0f).screen()
        val radius = token.decimal("size", 1f).coerceIn(.2f, 10f) * scale * .44f
        drawCircle(if (token.flag("dead")) Color.Gray else token.tint(), radius, center)
        drawCircle(Color.White, radius, center, style = Stroke(1.5f))
        if (token.flag("dead")) drawLine(Color.Black, center - Offset(radius*.7f, radius*.7f),
            center + Offset(radius*.7f, radius*.7f), 2f)
    }
    if (focus != null) {
        val x = focus.x.toFloat()
        val y = focus.y.toFloat()
        polygon(path, Color(0x557c5ce2), camera.project(x, y), camera.project(x+1, y),
            camera.project(x+1, y+1), camera.project(x, y+1), Color(0xffd7cbff))
    }
}
