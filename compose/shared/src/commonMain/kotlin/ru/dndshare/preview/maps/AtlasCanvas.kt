package ru.dndshare.preview.maps

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.*
import androidx.compose.ui.unit.*
import kotlinx.serialization.json.*
import kotlin.math.*
import org.jetbrains.compose.resources.decodeToImageBitmap
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

private class Frame(size: IntSize, image: ImageBitmap, zoom: Float, pan: Offset) {
    private val scale = zoom * min(size.width.toFloat()/image.width, size.height.toFloat()/image.height)
    val pixels = IntSize(max(1, (image.width*scale).roundToInt()), max(1, (image.height*scale).roundToInt()))
    val origin = IntOffset((size.width - pixels.width)/2 + pan.x.roundToInt(), (size.height - pixels.height)/2 + pan.y.roundToInt())

    fun position(row: JsonObject) = Offset(origin.x + row.decimal("x")*pixels.width,
        origin.y + row.decimal("y")*pixels.height)

    fun normalized(point: Offset): Offset? {
        val x = (point.x - origin.x)/pixels.width
        val y = (point.y - origin.y)/pixels.height
        return if (x in 0f..1f && y in 0f..1f) Offset(x,y) else null
    }
}

@Composable
internal fun AtlasCanvas(
    atlas: Atlas, active: String?, modifier: Modifier, enabled: Boolean,
    tap: (Offset, JsonObject?) -> Unit, move: (String,Offset) -> Unit,
) {
    val media = LocalMedia.current
    val url = atlas.source.text("imageUrl")
    val id = atlas.source.text("imageId").toLongOrNull()?.takeIf { it > 0 }
    val image = rememberRequest(media,url,id) {
        val address = when {
            url.startsWith("/api/") || url.startsWith("https://dndshare.ru/") ||
                url.startsWith("https://storage.yandexcloud.net/") -> url
            else -> "/api/storage/images/" + requireNotNull(id)
        }
        media.image(address).decodeToImageBitmap()
    }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var dragging by remember { mutableStateOf<JsonObject?>(null) }
    var marker by remember { mutableStateOf(Offset.Zero) }
    val click by rememberUpdatedState(tap)
    val drop by rememberUpdatedState(move)
    val editable by rememberUpdatedState(enabled)
    val labels = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall.copy(color = Color.White)
    Box(modifier.background(Share.colors.header).clipToBounds()) {
        Loaded(image) { bitmap ->
            val frame = Frame(viewport,bitmap,zoom,pan)
            val layout by rememberUpdatedState(frame)
            val stops = remember(atlas,active) {
                val rows = atlas.routes.sortedByDescending { it.text("id") == active }
                rows.flatMap { it.rows("points") }.map { atlas.resolve(it) }.distinctBy { it.text("id") }
            }
            fun hit(p: Offset, threshold: Float): JsonObject? = stops.minByOrNull {
                (layout.position(it)-p).getDistance()
            }?.takeIf { (layout.position(it)-p).getDistance() <= threshold }

            Canvas(Modifier.fillMaxSize().padding(bottom = 48.dp).onSizeChanged { viewport = it }
                .pointerInput(atlas,active) {
                    // One recognizer owns tap, drag, pan and pinch. A second finger cancels the edit.
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val target = hit(down.position, 16.dp.toPx()).takeIf { editable }
                        var transformed = false
                        var multi = false
                        var last = down.position
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.changes.any { it.isConsumed }) break
                                val pointer = event.changes.firstOrNull { it.id == down.id }
                                if (event.changes.count { it.pressed } > 1) {
                                    multi = true
                                    dragging = null
                                }
                                if (event.changes.none { it.pressed }) {
                                    if (!multi && editable && pointer?.changedToUp() == true) {
                                        if (dragging != null && target != null) {
                                            layout.normalized(marker)?.let { drop(target.text("id"),it) }
                                        } else if (!transformed) {
                                            layout.normalized(pointer.position)?.let { click(it,target) }
                                        }
                                        pointer.consume()
                                    }
                                    break
                                }
                                val pos = pointer?.position ?: last
                                if (multi || (pos-down.position).getDistance() > viewConfiguration.touchSlop) transformed = true
                                if (transformed) {
                                    if (target != null && !multi && editable) {
                                        dragging = target
                                        marker = layout.position(target) + pos - down.position
                                    } else {
                                        val old = zoom
                                        zoom = (zoom * event.calculateZoom()).coerceIn(.25f,16f)
                                        val center = event.calculateCentroid(useCurrent = false)
                                        if (center.isSpecified) {
                                            pan += event.calculatePan() + (center - Offset(size.width/2f,size.height/2f) - pan) * (1f - zoom/old)
                                        } else if (!multi) pan += pos - last
                                    }
                                    event.changes.forEach { it.consume() }
                                }
                                last = pos
                            }
                        } finally { dragging = null }
                    }
                }) {
                drawImage(bitmap, dstOffset = frame.origin, dstSize = frame.pixels, filterQuality = FilterQuality.Medium)
                for (route in atlas.routes.sortedBy { it.text("id") == active }) {
                    val chosen = active == route.text("id")
                    val color = route.tint().copy(alpha = if (chosen || active == null) 1f else .62f)
                    val points = route.rows("points").map { atlas.resolve(it) }
                    val coords = points.map { if (it == dragging) marker else frame.position(it) }
                    if (coords.isEmpty()) continue
                    val path = Path()
                    path.moveTo(coords[0].x,coords[0].y)
                    for (i in 1 until coords.size) {
                        val p = coords[i]
                        if (points[i].flag("control") && i < coords.lastIndex) {
                            val end = if (points[i+1].flag("control")) (p+coords[i+1])/2f else coords[i+1]
                            path.quadraticTo(p.x,p.y,end.x,end.y)
                        } else path.lineTo(p.x,p.y)
                    }
                    drawPath(path,Color.Black.copy(alpha=.52f),style=Stroke(5.dp.toPx(),cap=StrokeCap.Round))
                    drawPath(path,color,style=Stroke(3.dp.toPx(),cap=StrokeCap.Round))
                    var count = 0
                    points.forEachIndexed { index, point ->
                        val p = coords[index]
                        if (point.flag("control")) {
                            if (chosen) drawCircle(Color.White,4.dp.toPx(),p)
                        } else {
                            count++
                            if (p.x in -40f..(size.width+40f) && p.y in -40f..(size.height+40f)) {
                                val radius = if (chosen) 12.dp.toPx() else 9.dp.toPx()
                                drawCircle(Color.Black,radius+2.dp.toPx(),p)
                                drawCircle(color,radius,p)
                                drawCircle(Color.Black.copy(alpha=.37f),radius,p)
                                val text = labels.measure(count.toString(),style = style)
                                drawText(text,topLeft = p - Offset(text.size.width/2f,text.size.height/2f))
                            }
                        }
                    }
                }
            }
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Share.colors.surface),
                horizontalArrangement = Arrangement.Center) {
                ShareTextButton({ zoom = (zoom / 1.4f).coerceAtLeast(.25f) }) { Text("−") }
                ShareTextButton({ zoom = 1f; pan = Offset.Zero }) { Text("Вписать") }
                ShareTextButton({ zoom = (zoom * 1.4f).coerceAtMost(16f) }) { Text("+") }
            }
        }
    }
}
