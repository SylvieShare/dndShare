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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.focus.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.*
import androidx.compose.ui.graphics.*
import ru.dndshare.preview.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.sceneBlockWidth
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

internal class StoryCanvasState {
    val encounter = EncounterSelection()
    var chapter by mutableStateOf<JsonObject?>(null)
    var scene by mutableStateOf<JsonObject?>(null)
    var arcId by mutableStateOf<Long?>(null)
    var combatSource by mutableStateOf<String?>(null)
    private val boards = mutableMapOf<Pair<StoryKind,Long>,StoryLayout>()
    fun board(kind: StoryKind,parent: Long) = boards.getOrPut(kind to parent) { StoryLayout() }
}

internal class StoryLayout {
    val positions = mutableStateMapOf<Long,Offset>()
    val selected = mutableStateListOf<Long>()
    var multiple by mutableStateOf(false)
    var scale by mutableFloatStateOf(0f)
    var translation by mutableStateOf(Offset.Zero)
    fun choose(id: Long) {
        if (multiple) {
            if (id in selected) selected.remove(id) else selected.add(id)
        } else {
            selected.clear()
            selected.add(id)
        }
    }
}

private const val nodeWidth = 236f
private const val nodeHeight = 156f
private val standardHalf = Offset(nodeWidth/2,nodeHeight/2)

@Composable
internal fun StoryGraph(
    kind: StoryKind, rows: List<JsonObject>, edges: List<JsonObject>, layout: StoryLayout, busy: Boolean,
    inspect: (JsonObject) -> Unit, refs:BlockReferences, enter: (JsonObject) -> Unit, applySelection: (Set<Long>,String?) -> Unit,
    resize:(Long,Int)->Unit,save: (Map<Long,Pair<Float,Float>>) -> Unit,
) {
    val density = LocalDensity.current.density
    val colors = Share.colors
    var box by remember(layout) { mutableStateOf<Rect?>(null) }
    val nodes = remember(rows) { rows.associate { it.recordId() to it.graphPoint() } }
    var drag by remember(layout,rows) { mutableStateOf<BlockSizePreview?>(null) }
    var epoch by remember(layout) { mutableIntStateOf(0) }
    val baseSizes = remember(rows,kind) { rows.associate { it.recordId() to
        if (kind==StoryKind.Block) blockHalfSize(it) else standardHalf } }
    val sizes=drag?.let { active ->
        val row=rows.firstOrNull { it.recordId()==active.id } ?: return@let null
        baseSizes+(active.id to blockHalfSize(row,active.width))
    } ?: baseSizes
    val positions = layout.positions
    val selection = layout.selected
    val pending = positions.filter { (id, point) -> id in nodes && nodes[id] != point }
    val focus = remember { FocusRequester() }
    var selecting by remember(layout) { mutableStateOf(false) }
    var deleting by remember(layout) { mutableStateOf(false) }
    var ctrl by remember { mutableStateOf(false) }
    val chosen = selection.filterTo(mutableSetOf()) { it in nodes }
    if (selecting) ActionMenu(onDismissRequest = { selecting = false },
        title = { ShareHeading("Выбрано · " + chosen.size) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (chosen.size > 200) ShareHint("Допустимо не более 200 записей.")
                if (kind != StoryKind.Block) {
                    ShareHint("Изменить статус")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((id,label) in chapterLabels) {
                            ShareChip(false,{
                                selecting = false
                                applySelection(chosen,id)
                            },enabled = chosen.size in 1..200 && !busy) { Text(label) }
                        }
                    }
                }
                ShareTextButton({ selection.clear(); selection.addAll(nodes.keys) }) { Text("Выбрать все") }
                ShareTextButton({ selecting = false; deleting = true },enabled = chosen.size in 1..200 && !busy) {
                    Text("Удалить выбранные",color=Share.colors.danger)
                }
            }
        },confirmButton = { ShareTextButton({ selecting = false }) { Text("Закрыть") } })
    if (deleting) ShareDialog(onDismissRequest = { deleting = false },
        title = { ShareHeading("Удалить выбранные записи?") },
        text = { Text("Выбрано · " + chosen.size + ". Связи этих записей тоже будут удалены.") },
        confirmButton = { ShareButton({ deleting = false; applySelection(chosen,null) },
            destructive = true,enabled = chosen.size in 1..200 && !busy) { Text("Удалить") } },
        dismissButton = { ShareTextButton({ deleting = false }) { Text("Отмена") } })
    LaunchedEffect(layout) { focus.requestFocus() }
    LaunchedEffect(nodes) {
        selection.removeAll { it !in nodes }
        positions.keys.toList().forEach { id ->
            if (id !in nodes || positions[id] == nodes[id]) positions.remove(id)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().background(colors.background)
        .onPreviewKeyEvent { event ->
            ctrl = event.isCtrlPressed || event.isMetaPressed
            when {
                event.type != KeyEventType.KeyDown -> false
                event.key==Key.Escape && drag!=null -> { drag=null;epoch++;true }
                drag!=null -> false
                (event.key == Key.Delete || event.key == Key.Backspace) && chosen.size in 1..200 && !busy -> {
                    deleting = true
                    true
                }
                event.key == Key.Escape -> { selection.clear(); layout.multiple = false; true }
                event.key == Key.A && (event.isCtrlPressed || event.isMetaPressed) -> {
                    layout.multiple = true
                    selection.clear()
                    selection.addAll(nodes.keys)
                    true
                }
                else -> false
            }
        }.focusRequester(focus).focusable()) {
        val width = maxWidth.value
        val height = maxHeight.value
        fun fit(points: Map<Long, Offset>, opening:Boolean=false): Pair<Float,Offset> {
            val x = points.values.minOf { it.x }
            val y = points.values.minOf { it.y }
            val content = Offset(points.entries.maxOf { (id,p) -> p.x + 2*sizes.getValue(id).x }-x,
                points.entries.maxOf { (id,p) -> p.y + 2*sizes.getValue(id).y }-y)
            val minScale=if (opening && width<560 && kind==StoryKind.Block) .86f else .18f
            val ratio = minOf((width-28f)/content.x,(height-136f)/content.y).coerceIn(minScale,1f)
            val left = minOf(88f,maxOf(14f,(width-content.x*ratio)/2f))
            return ratio to (Offset(left,if (kind!=StoryKind.Chapter) 10f else if (width < 560f) 70f else 22f) - Offset(x,y)*ratio)
        }
        val initial = remember(nodes,sizes,width,height) { fit(nodes,opening=true) }
        val zoom = layout.scale.takeIf { it > 0 } ?: initial.first
        val pan = if (layout.scale > 0) layout.translation else initial.second
        fun project(point: Offset) = (point * zoom + pan) * density
        fun transform(center: Offset, change: Offset, factor: Float) {
            if (drag!=null) return
            val old = layout.scale.takeIf { it > 0 } ?: initial.first
            val offset = if (layout.scale > 0) layout.translation else initial.second
            val next = (old*factor).coerceIn(.15f,3.2f)
            layout.translation = center / density + (offset - center / density)*(next/old) + change/density
            layout.scale = next
        }
        Box(Modifier.fillMaxSize().pointerInput(layout,width,height,nodes) {
            detectTransformGestures { center,delta,factor,_ -> transform(center,delta,factor) }
        }.pointerInput(layout,width,height,nodes,sizes,ctrl) {
            if (ctrl) {
                var origin = Offset.Zero
                val initialIds = selection.toSet()
                detectDragGestures(
                    onDragStart = { origin = it; layout.multiple = true },
                    onDragCancel = { box = null },
                    onDragEnd = { box = null },
                ) { change,_ ->
                    change.consume()
                    val p = change.position
                    val rect = Rect(
                        minOf(origin.x,p.x),minOf(origin.y,p.y),maxOf(origin.x,p.x),maxOf(origin.y,p.y))
                    box = rect
                    val next = nodes.keys.filter { id ->
                        val point = project(positions[id] ?: nodes.getValue(id))
                        val end = point + sizes.getValue(id)*(2f*zoom*density)
                        rect.overlaps(Rect(point,end))
                    }
                    selection.clear()
                    selection.addAll((initialIds + next).toList())
                }
            }
        }.pointerInput(layout,width,height,nodes) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    if (event.type == PointerEventType.Scroll) {
                        val change = event.changes.first()
                        transform(change.position,Offset.Zero,if (change.scrollDelta.y > 0) .9f else 1.1f)
                        change.consume()
                    }
                }
            }
        }.pointerInput(layout) { detectTapGestures { selection.clear(); focus.requestFocus() } }) {
            Canvas(Modifier.fillMaxSize()) {
                val gap = (24.dp.toPx()*zoom).coerceAtLeast(13.dp.toPx())
                var y = (pan.y*density)%gap
                while (y < size.height) {
                    var x = (pan.x*density)%gap
                    while (x < size.width) {
                        drawCircle(colors.muted.copy(alpha=.21f),.9.dp.toPx(),Offset(x,y))
                        x += gap
                    }
                    y += gap
                }
                for (edge in edges) {
                    val (from,to) = edge.ends(kind)
                    val a = positions[from] ?: nodes[from] ?: continue
                    val b = positions[to] ?: nodes[to] ?: continue
                    val left = sizes[from] ?: continue
                    val right = sizes[to] ?: continue
                    val vector = b+right-a-left
                    fun distance(half:Offset) = maxOf(kotlin.math.abs(vector.x)/half.x,kotlin.math.abs(vector.y)/half.y)
                    if (distance(left)<.01f || distance(right)<.01f) continue
                    val horizontal = kotlin.math.abs(vector.x)>left.x+right.x
                    val sideX = if (vector.x>0) 1f else -1f
                    val curve = horizontal && kind==StoryKind.Block
                    val fromP = project(a+left+if (curve) Offset(left.x*sideX,0f) else vector/distance(left))
                    val toP = project(b+right-if (curve) Offset(right.x*sideX,0f) else vector/distance(right))
                    val line = colors.highlight.copy(alpha=.86f)
                    if (curve) {
                        val bend = ((toP.x-fromP.x)*.58f).coerceIn(-100.dp.toPx(),100.dp.toPx())
                        val path=Path().apply {
                            moveTo(fromP.x,fromP.y)
                            cubicTo(fromP.x+bend,fromP.y,toP.x-bend,toP.y,toP.x,toP.y)
                        }
                        drawPath(path,line,style=Stroke(2.dp.toPx(),cap=StrokeCap.Round))
                    } else drawLine(line,fromP,toP,2.dp.toPx(),cap = StrokeCap.Round)
                    val dir = if (curve) Offset(sideX,0f) else vector/vector.getDistance()
                    val wing = Offset(dir.y,-dir.x)
                    val len = minOf(9.dp.toPx(),(toP-fromP).getDistance()*.45f)
                    for (side in listOf(-1f,1f)) {
                        drawLine(line,toP,toP-dir*len+wing*(side*len*.6f),2.dp.toPx())
                        if (edge["bidirectional"] == JsonPrimitive(true))
                            drawLine(line,fromP,fromP+dir*len+wing*(side*len*.6f),2.dp.toPx())
                    }
                }
            }
            rows.forEach { row ->
                val id = row.recordId()
                val middle=sizes.getValue(id)
                val center = project((positions[id] ?: nodes.getValue(id))+middle)
                if (center.x + middle.x*density*zoom < 0 || center.x-middle.x*density*zoom > width*density ||
                    center.y + middle.y*density*zoom < 0 || center.y-middle.y*density*zoom > height*density) return@forEach
                key(id) {
                    val control = Modifier.semantics {
                        contentDescription = row.recordTitle()
                        onClick { layout.choose(id); if (!layout.multiple) inspect(row); true }
                    }.offset { IntOffset((center.x-middle.x*density).roundToInt(),
                        (center.y-middle.y*density).roundToInt()) }
                        .wrapContentSize(Alignment.TopStart,unbounded=true)
                        .requiredSize((middle.x*2).dp,(middle.y*2).dp)
                        .graphicsLayer { scaleX = zoom; scaleY = zoom }
                        .pointerInput(id,busy,nodes) {
                            if (!busy) detectDragGesturesAfterLongPress(onDragStart = {
                                if (id !in selection) { selection.clear(); selection.add(id) }
                            }) { change,delta ->
                                change.consume()
                                for (member in selection) {
                                    val old = positions[member] ?: nodes[member] ?: continue
                                    positions[member] = old + delta / density
                                }
                            }
                        }.pointerInput(id,layout,row) {
                            detectTapGestures(
                                onTap = {
                                    if (ctrl) layout.multiple = true
                                    layout.choose(id)
                                    if (!layout.multiple) inspect(row)
                                },
                                onDoubleTap = { enter(row) },
                            )
                        }
                    if (kind==StoryKind.Block) {
                        BlockCard(row,refs,id in selection,control)
                        if (!busy && !layout.multiple && !ctrl) {
                            val edge=center+Offset(middle.x*density*zoom,0f)
                            BlockWidthHandle(id,row.recordTitle(),edge,middle.y*2*density*zoom,zoom,
                                row.sceneBlockWidth(),(middle.x*2).roundToInt(),drag?.id==id,epoch,
                                preview={ value ->
                                    if (value==null) {
                                        if (drag?.id==id) drag=null
                                    } else {
                                        if (drag==null) {
                                            focus.requestFocus()
                                            layout.scale=zoom
                                            layout.translation=pan
                                        }
                                        drag=BlockSizePreview(id,value)
                                    }
                                },save={ resize(id,it) })
                        }
                    } else StoryNode(row,kind,id in selection,control,zoom)
                }
            }
        }
        drag?.let {
            Text("Ширина · "+it.width,Modifier.align(Alignment.TopCenter).padding(10.dp)
                .background(colors.popup,MaterialTheme.shapes.small).padding(8.dp),color=colors.highlight)
        }
        box?.let { area ->
            Canvas(Modifier.fillMaxSize()) {
                drawRect(colors.accent.copy(alpha = .14f),area.topLeft,area.size)
                drawRect(colors.highlight,area.topLeft,area.size,style = Stroke(1.dp.toPx()))
            }
        }
        Row(Modifier.align(Alignment.BottomEnd).padding(8.dp)
            .horizontalScroll(rememberScrollState()).background(colors.popup,MaterialTheme.shapes.medium),
            verticalAlignment = Alignment.CenterVertically) {
            if (layout.multiple && chosen.isNotEmpty()) {
                ShareButton({ selecting = true }, enabled = !busy) { Text("Действия · " + chosen.size) }
            }
            if (pending.isNotEmpty()) {
                ShareButton({ save(pending.mapValues { it.value.x to it.value.y }) },
                    enabled = pending.size <= 200 && !busy) { Text("Сохранить · " + pending.size) }
                ShareTextButton({ positions.clear() }, enabled = !busy) { Text("Вернуть") }
            }
            ShareTextButton({ transform(Offset(width,height)*(.5f*density),Offset.Zero,.8f) }) { Text("−") }
            ShareTextButton({
                val (factor,start) = fit(nodes+pending)
                layout.scale = factor
                layout.translation = start
            }) { Text("Вписать") }
            ShareTextButton({ transform(Offset(width,height)*(.5f*density),Offset.Zero,1.25f) }) { Text("+") }
            ShareChip(layout.multiple,{
                layout.multiple = !layout.multiple
                if (!layout.multiple) selection.clear()
            }) { Text(if (layout.multiple) "Выбрано · " + selection.size else "Выбрать") }
        }
    }
}

@Composable
internal fun StoryNode(row: JsonObject,kind: StoryKind,active: Boolean,modifier: Modifier,zoom: Float) {
    val compact = zoom < .82f
    val colors = Share.colors
    val status = when (row.text("status")) {
        "draft" -> "ЧЕРНОВИК"
        "ready" -> "ПОДГОТОВЛЕНА"
        "in_progress" -> "В ИГРЕ"
        "completed" -> "ЗАВЕРШЕНА"
        else -> chapterLabels[row.text("status")].orEmpty().uppercase()
    }
    val type = when(kind) {
        StoryKind.Chapter -> "ГЛАВА"
        StoryKind.Scene -> "СЦЕНА"
        else -> "БЛОК"
    }
    ShareTile(modifier,selected = active,framed = true,padding = PaddingValues(0.dp),gap = 0.dp,color = colors.header) {
        Box(Modifier.fillMaxWidth().height(if (compact) 78.dp else 92.dp).background(Brush.linearGradient(listOf(colors.active,
            colors.accent.copy(alpha=.10f),colors.raised)))) {
            val url = row.text("imageUrl")
            if (url.isNotBlank()) Artwork(url,row.recordTitle(),Modifier.fillMaxSize())
            if (status.isNotBlank()) Text(status,Modifier.align(Alignment.TopEnd).padding(8.dp)
                .background(colors.header,MaterialTheme.shapes.small).padding(horizontal = 8.dp,vertical = 4.dp),
                color = if (row.text("status") == "ready") colors.highlight else colors.muted,
                style = MaterialTheme.typography.labelSmall.copy(fontSize=if (compact) 16.sp else 11.sp))
        }
        HorizontalDivider(color = colors.border)
        Column(Modifier.padding(horizontal = 12.dp,vertical = 9.dp)) {
            Text(type + " " + row.text("number"),style = MaterialTheme.typography.labelSmall.copy(fontSize=if (compact) 16.sp else 11.sp),color = colors.highlight)
            Text(row.recordTitle(),maxLines = 1,overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.displayLarge.copy(fontSize = if (compact) 23.sp else 17.sp,lineHeight = if (compact) 30.sp else 22.sp))
        }
    }
}
