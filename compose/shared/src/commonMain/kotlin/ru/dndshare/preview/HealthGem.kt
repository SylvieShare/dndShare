package ru.dndshare.preview

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.dp
import kotlin.math.sin

@Composable
internal fun HealthGem(fraction: Float, color: Color, pulse: Boolean, tight: Boolean) {
    val clock = LocalDieClock.current
    DisposableEffect(clock) {
        if (clock != null) clock.users++
        onDispose { if (clock != null) clock.users-- }
    }
    val level = animateFloatAsState(fraction, tween(540))
    Spacer(Modifier.size(if (tight) 23.dp else 30.dp).drawWithCache {
        val heart = Path().apply {
            moveTo(16f, 7f)
            lineTo(11f, 3f)
            lineTo(5f, 4f)
            lineTo(1.5f, 9f)
            lineTo(2.5f, 16f)
            lineTo(16f, 29f)
            lineTo(29.5f, 16f)
            lineTo(30.5f, 9f)
            lineTo(27f, 4f)
            lineTo(21f, 3f)
            close()
        }
        val shine = Path().apply {
            moveTo(0f, 0f)
            lineTo(18f, 0f)
            lineTo(7f, 17f)
            lineTo(0f, 15f)
            close()
        }
        val facet = Path().apply {
            moveTo(26f, 7f)
            lineTo(32f, 10f)
            lineTo(32f, 30f)
            lineTo(16f, 30f)
            close()
        }
        val liquid = Path()
        val rim = Stroke(1.45f, join = StrokeJoin.Round)
        val unit = size.minDimension / 32f
        onDrawBehind {
            val time = clock?.seconds ?: 0f
            val beat = if (pulse) (1f + sin(time * 4f)) * .5f else 0f
            val fill = level.value
            scale(unit, unit, Offset.Zero) {
                drawPath(heart, Color(0xff161622))
                clipPath(heart) {
                    drawRect(color.copy(alpha = .13f + beat * .26f))
                    if (fill > 0f) {
                        val y = 28f - 26f * fill
                        val wave = sin(time * 2.5f) * 1.8f
                        liquid.reset()
                        liquid.moveTo(0f, y)
                        liquid.cubicTo(9f, y + wave, 22f, y - wave, 32f, y)
                        liquid.lineTo(32f, 32f)
                        liquid.lineTo(0f, 32f)
                        liquid.close()
                        drawPath(liquid, color)
                        drawPath(liquid, Color.White.copy(alpha = .52f), style = Stroke(.8f))
                        for (i in 0..2) {
                            val phase = (time * .32f + i * .31f) % 1f
                            drawCircle(Color.White.copy(alpha = .55f * sin(phase * 3.14159f).coerceIn(0f, 1f)),
                                .85f, Offset(10f + i * 5f, 24f - phase * (24f - y)))
                        }
                    }
                    drawPath(shine, Color.White.copy(alpha = .2f))
                    drawPath(facet, Color.Black.copy(alpha = .19f))
                    drawLine(Color.White.copy(alpha = .75f), Offset(5f, 10f), Offset(8f, 6f), 1.4f, StrokeCap.Round)
                }
                drawPath(heart, Color(0xff12121c), style = Stroke(3f, join = StrokeJoin.Round))
                drawPath(heart, color, style = rim)
            }
        }
    })
}
