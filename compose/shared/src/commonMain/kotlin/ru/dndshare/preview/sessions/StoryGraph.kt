package ru.dndshare.preview.sessions

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.sylvieshare.ui.*
import kotlin.math.roundToInt

internal fun JsonObject.recordId() = text("id").toLong()
internal fun JsonObject.recordTitle() = text("name").ifBlank { text("title") }.ifBlank { "Блок №" + text("id") }

internal fun JsonObject.graphPoint() = Offset(text("positionX").toFloatOrNull() ?: 0f, text("positionY").toFloatOrNull() ?: 0f)

internal fun JsonObject.ends(kind: StoryKind): Pair<Long?,Long?> {
    val type = when (kind) {
        StoryKind.Chapter -> "Chapter"
        StoryKind.Scene -> "Scene"
        else -> "Item"
    }
    return text("from" + type + "Id").toLongOrNull() to text("to" + type + "Id").toLongOrNull()
}

@Composable
internal fun StoryGraph(
    kind: StoryKind, rows: List<JsonObject>, edges: List<JsonObject>, selected: Long?, busy: Boolean,
    choose: (Long) -> Unit, save: (Map<Long,Pair<Float,Float>>) -> Unit,
) {
    val density = LocalDensity.current.density
    val colors = Share.colors
    val nodes = remember(rows) { rows.associate { it.recordId() to it.graphPoint() } }
    val positions = remember(nodes) { mutableStateMapOf<Long,Offset>() }
    val bounds = remember(nodes) {
        val x = nodes.values.minOf { it.x }
        val y = nodes.values.minOf { it.y }
        Offset(x, y) to Offset(nodes.values.maxOf { it.x } - x + 172f, nodes.values.maxOf { it.y } - y + 84f)
    }
    val pending = positions.filter { (id, point) -> nodes[id] != point }
    BoxWithConstraints(Modifier.fillMaxWidth().height(360.dp).clipToBounds().background(colors.surface, MaterialTheme.shapes.large)) {
        val scale = minOf((maxWidth.value - 28f) / bounds.second.x, 332f / bounds.second.y).coerceIn(.18f, 1f)
        val start = Offset(14f,14f) - bounds.first * scale
        var zoom by remember(nodes, maxWidth) { mutableFloatStateOf(scale) }
        var pan by remember(nodes, maxWidth) { mutableStateOf(start) }
        fun project(point: Offset) = (point * zoom + pan) * density
        Box(Modifier.fillMaxSize().pointerInput(nodes, density) {
            detectTransformGestures { center, delta, factor, _ ->
                val next = (zoom * factor).coerceIn(.18f, 2.5f)
                pan = center / density + (pan - center / density) * (next / zoom) + delta / density
                zoom = next
            }
        }) {
            Canvas(Modifier.fillMaxSize()) {
                for (edge in edges) {
                    val (from,to) = edge.ends(kind)
                    val a = positions[from] ?: nodes[from] ?: continue
                    val b = positions[to] ?: nodes[to] ?: continue
                    val mid = Offset(86f,42f)
                    drawLine(colors.highlight,project(a + mid),project(b + mid),2.dp.toPx())
                }
            }
            rows.forEach { row ->
                val id = row.recordId()
                val absolute = project(positions[id] ?: nodes.getValue(id))
                val center = absolute + Offset(86f,42f) * density * zoom
                key(id) {
                    ShareTile(Modifier.offset { IntOffset((center.x - 86.dp.roundToPx()).roundToInt(),
                        (center.y - 42.dp.roundToPx()).roundToInt()) }
                        .requiredSize(172.dp,84.dp)
                        .graphicsLayer { scaleX = zoom; scaleY = zoom }
                        .pointerInput(id, busy, nodes) {
                            if (!busy) detectDragGesturesAfterLongPress(
                                onDragStart = { choose(id) },
                            ) { change, delta ->
                                change.consume()
                                positions[id] = (positions[id] ?: nodes.getValue(id)) + delta / density
                            }
                        },
                        onClick = { choose(id) }, selected = id == selected, color = colors.raised,
                        padding = PaddingValues(10.dp), gap = 4.dp) {
                        Text(row.recordTitle(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        ShareHint(row.text("number").ifBlank { "№$id" })
                    }
                }
            }
        }
        ShareTextButton({ zoom = scale; pan = start }, Modifier.align(Alignment.BottomCenter).background(colors.header, MaterialTheme.shapes.small)) {
            Text("Вписать")
        }
    }
    if (pending.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ShareButton({ save(pending.mapValues { it.value.x to it.value.y }) }, enabled = pending.size <= 200 && !busy) {
                Text("Сохранить позиции · " + pending.size)
            }
            ShareTextButton({ positions.clear() }, enabled = !busy) { Text("Вернуть") }
        }
    } else ShareHint("Нажмите на карточку, чтобы выбрать. Удерживайте и перетаскивайте для изменения позиции.")
}
