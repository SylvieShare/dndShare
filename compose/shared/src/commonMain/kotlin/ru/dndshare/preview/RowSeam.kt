package ru.dndshare.preview

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import ru.sylvieshare.ui.Share
import ru.sylvieshare.ui.ShareWindow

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
            val depth = ((next() % 57u).toInt() - 28) / 100f
            add(Offset(x / 1000f, if (x == 0 || x == 1000) 0f else depth))
            if (x == 1000) break
            x = minOf(1000, x + 18 + (next() % 25u).toInt())
        }
    }
}

private val straight = listOf(Offset.Zero, Offset(1f, 0f))

internal class RowSeam(row: Int, val column: Int, val columns: Int, last: Boolean) {
    private val variant = row + column * 2
    val topIsFirst = row == 0
    val top = if (topIsFirst) straight else contours[variant % contours.size]
    val bottom = if (last) straight else contours[(variant + 1) % contours.size]
    val side = contours[(row + 3) % contours.size]
    // Drawing reads the measured height, so a short cell shares its taller neighbour's boundary.
    val rowHeight = mutableIntStateOf(0)
}

private fun Path.edge(points: List<Offset>, length: Float, depth: Float, origin: Offset,
                      vertical: Boolean = false, reverse: Boolean = false) {
    for (point in if (reverse) points.asReversed() else points) {
        val along = point.x * length
        val across = point.y * depth
        if (vertical) lineTo(origin.x + across, origin.y + along)
        else lineTo(origin.x + along, origin.y + across)
    }
}

@Composable
internal fun Modifier.rowDivider(seam: RowSeam): Modifier {
    val ink = Share.colors.outline
    val bleed = if (LocalWindow.current == ShareWindow.Desktop) 0.dp else 16.dp
    return drawWithCache {
        val depth = 11.dp.toPx()
        val left = if (seam.column == 0) -bleed.toPx() else 0f
        val right = if (seam.column == seam.columns - 1) size.width + bleed.toPx() else size.width
        val height = seam.rowHeight.intValue.toFloat()
        val path = Path()
        if (seam.bottom !== straight) {
            path.moveTo(left, height)
            path.edge(seam.bottom, right - left, depth, Offset(left, height))
        }
        if (seam.columns > 1 && seam.column == 0) {
            path.moveTo(size.width, 0f)
            path.edge(seam.side, height, depth, Offset(size.width, 0f), vertical = true)
        }
        val stroke = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round)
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
    val bleed = if (LocalWindow.current == ShareWindow.Desktop) 0.dp else 16.dp
    return drawWithCache {
        val depth = 11.dp.toPx()
        val left = if (seam.column == 0) -bleed.toPx() else 0f
        val right = if (seam.column == seam.columns - 1) size.width + bleed.toPx() else size.width
        val height = if (lifted) size.height else seam.rowHeight.intValue.toFloat()
        val path = Path().apply {
            moveTo(left, 0f)
            edge(seam.top, right - left, depth, Offset(left, 0f))
            if (seam.columns > 1 && seam.column == 0) {
                edge(seam.side, height, depth, Offset(right, 0f), vertical = true)
            } else lineTo(right, height)
            edge(seam.bottom, right - left, depth, Offset(left, height), reverse = true)
            if (seam.column > 0) edge(seam.side, height, depth, Offset.Zero, vertical = true, reverse = true)
            close()
        }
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
