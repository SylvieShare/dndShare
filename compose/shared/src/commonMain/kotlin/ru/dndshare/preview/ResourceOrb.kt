package ru.dndshare.preview

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import kotlin.math.sin

/** Static in the chronicle. Only live controls subscribe to the shared animation clock. */
@Composable
internal fun ResourceOrb(color:Color,modifier:Modifier,filled:Boolean=true,next:Int=0,ambient:Boolean=false) {
    val fraction by animateFloatAsState(if (filled) 1f else 0f, tween(340))
    val clock = if (ambient) LocalDieClock.current else null
    DisposableEffect(clock, filled) {
        if (filled && clock != null) clock.users++
        onDispose { if (filled && clock != null) clock.users-- }
    }
    Spacer(modifier.drawWithCache {
        val radius = size.minDimension * .46f
        val center = size.center
        val glass = Color(0xff171822)
        val r = radius - 2.dp.toPx()
        val bowl = Path().apply { addOval(Rect(center, r)) }
        val surface = Path()
        val liquid = Path()
        val pigment = Brush.verticalGradient(listOf(lerp(color, Color.White, .18f), lerp(color, glass, .15f)),
            startY = center.y - r, endY = center.y + r)
        val stroke = Stroke(1.5.dp.toPx(), join = StrokeJoin.Round)
        onDrawBehind {
            drawCircle(glass, radius)
            drawCircle(lerp(Color(0xff545561), color, fraction * .82f), radius, style = stroke)
            if (fraction > 0f) {
                val time = (clock?.seconds ?: 0f) + next * 1.3f
                val line = center.y + r - r * 1.82f * fraction
                val wave = r * .11f * sin(time * 1.7f)
                fun Path.drawSurface() {
                    reset()
                    moveTo(0f, line)
                    cubicTo(size.width * .3f, line + wave, size.width * .7f, line - wave, size.width, line)
                }
                surface.drawSurface()
                liquid.drawSurface()
                liquid.lineTo(size.width, size.height)
                liquid.lineTo(0f, size.height)
                liquid.close()
                clipPath(bowl) {
                    drawPath(liquid, pigment)
                    drawPath(surface, Color.White.copy(alpha = .48f), style = Stroke(.85.dp.toPx()))
                    if (fraction > .7f) {
                        val phase = time * .32f % 1f
                        drawCircle(Color.White.copy(alpha = .55f * sin(phase * 3.14159f).coerceIn(0f, 1f)),
                            r * .09f, center + Offset(.29f * r, (.72f - phase * 1.26f) * r))
                    }
                }
            }
            drawArc(Color.White.copy(alpha = .24f + fraction * .19f), startAngle = 213f, sweepAngle = 31f,
                useCenter = false, topLeft = center - Offset(r * .74f, r * .74f),
                size = Size(r * 1.48f, r * 1.48f), style = Stroke(1.dp.toPx(), cap = StrokeCap.Round))
        }
    })
}
