package ru.dndshare.preview.maps

import androidx.compose.ui.geometry.*
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import kotlinx.serialization.json.*
import kotlin.math.*
import ru.dndshare.client.maps.*

internal fun Vertex.screen() = Offset(x, y)

internal fun Color.brightness(f: Float) = Color((red*f).coerceIn(0f,1f),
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

internal fun Scene.lit(piece: Piece): Color {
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

internal fun DrawScope.drawScene(scene: Scene, camera: MapCamera, rendered: RenderedScene?, grid: Boolean, focus: GridCell?, fog: ImageBitmap? = null,
                                 ground:List<GroundRun> = emptyList(),editor:Boolean=false) {
    val threeD = rendered != null
    val path = Path()
    val scale = camera.side
    val w = camera.width.toFloat()
    val h = camera.height.toFloat()
    val a = camera.project(0f, 0f)
    val b = camera.project(w, 0f)
    val c = camera.project(w, h)
    val d = camera.project(0f, h)
    if (!editor || !threeD) polygon(path, Color(0xff28272f), a, b, c, d, Color(0xff625d73))
    if (ground.isNotEmpty()) {
        val surface = Color(0xff716889)
        val dim = surface.brightness(.52f)
        // The clipped footprint has no side walls, cast shadows or picking ID.
        // A 2D view already has an explored-area veil above the terrain.
        for (run in ground) {
            val left = run.start/8f
            val right = run.end/8f
            val upper = run.row/8f
            val lower = run.bottom/8f
            polygon(path,if (threeD && run.explored) dim else surface,
                camera.project(left,upper),camera.project(right,upper),
                camera.project(right,lower),camera.project(left,lower))
        }
    }
    fun gridLines() {
        if (scale < 5f || !grid) return
        val gridColor = Color(0x33e5dffb)
        for (x in 1 until camera.width) drawLine(gridColor, camera.project(x.toFloat(),0f).screen(),
            camera.project(x.toFloat(),h).screen())
        for (y in 1 until camera.height) drawLine(gridColor, camera.project(0f,y.toFloat()).screen(),
            camera.project(w,y.toFloat()).screen())
    }
    if (rendered != null) {
        gridLines()
        drawImage(rendered.image,dstSize = IntSize(size.width.roundToInt(),size.height.roundToInt()),
            filterQuality = FilterQuality.Low)
    } else {
        for (piece in scene.pieces) {
            val tint = scene.lit(piece)
            if (piece.key == "objects") drawCircle(tint,piece.width*scale/2f,
                camera.project(piece.centerX,piece.centerY).screen())
            else {
                val x = piece.x
                val y = piece.y
                polygon(path,tint,camera.project(x,y),camera.project(x+piece.width,y),
                    camera.project(x+piece.width,y+piece.height),camera.project(x,y+piece.height),
                    Color.Black.copy(alpha=.24f))
            }
        }
        gridLines()
        if (fog!=null) drawImage(fog,dstOffset=androidx.compose.ui.unit.IntOffset(a.x.roundToInt(),a.y.roundToInt()),
            dstSize = IntSize((w*scale).roundToInt().coerceAtLeast(1),(h*scale).roundToInt().coerceAtLeast(1)),
            filterQuality=FilterQuality.None)
    }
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
        val fill = if (token.flag("dead")) Color.Gray else token.tint()
        drawCircle(if (token.flag("hidden") || token.flag("physical")) fill.copy(alpha=.35f) else fill,radius,center)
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
