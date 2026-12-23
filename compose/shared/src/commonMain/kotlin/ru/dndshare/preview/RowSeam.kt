package ru.dndshare.preview

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import ru.sylvieshare.ui.Share

// Same fixed contours as frontend/src/shared/ui/roughRowSeam.js, normalized to the cell.
private val contours = listOf(173, 521, 947, 1381, 2017).map { seed ->
    var state = seed.toUInt()
    fun next(): UInt {
        state = state * 1664525u + 1013904223u
        return state
    }
    buildList {
        var x = 0
        while (true) {
            add(Offset(x / 1000f, ((next() % 57u).toInt() - 28) / 100f))
            if (x == 1000) break
            x = minOf(1000, x + 18 + (next() % 25u).toInt())
        }
    }
}

private val straight = listOf(Offset.Zero, Offset(1f, 0f))

internal class RowSeam(row: Int, column: Int, last: Boolean) {
    private val variant = row + column * 2
    val top = if (row == 0) straight else contours[variant % contours.size]
    val bottom = if (last) straight else contours[(variant + 1) % contours.size]
}

@Composable
internal fun Modifier.rowDivider(seam: RowSeam): Modifier {
    if (seam.top === straight) return this
    val ink = Share.colors.outline.copy(alpha = .8f)
    val depth = Share.sizes.small
    return drawWithCache {
        val path = Path()
        seam.top.forEachIndexed { i, point ->
            val x = point.x * size.width
            val y = point.y * depth.toPx()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        val stroke = Stroke(width = density, join = StrokeJoin.Round)
        onDrawWithContent {
            drawContent()
            drawPath(path, ink, style = stroke)
        }
    }
}

@Composable
internal fun Modifier.rowHighlight(seam: RowSeam, selected: Boolean, lifted: Boolean): Modifier {
    val strength = animateFloatAsState(if (selected || lifted) 1f else 0f, tween(if (selected) 90 else 160))
    val accent = Share.colors.accent
    val surface = Share.colors.surface
    val depth = Share.sizes.small
    return drawWithCache {
        val path = Path()
        seam.top.forEachIndexed { i, point ->
            val x = point.x * size.width
            val y = point.y * depth.toPx()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        for (point in seam.bottom.asReversed()) {
            path.lineTo(point.x * size.width, size.height + point.y * depth.toPx())
        }
        path.close()
        val brush = Brush.horizontalGradient(
            0f to accent.copy(alpha = .32f), .32f to accent.copy(alpha = .13f),
            .86f to accent.copy(alpha = .13f), 1f to accent.copy(alpha = .26f),
        )
        onDrawBehind {
            if (lifted) drawPath(path, surface)
            if (strength.value > 0f) drawPath(path, brush, alpha = strength.value)
        }
    }
}
