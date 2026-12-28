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
import kotlinx.coroutines.delay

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

private val zoomInKeys=setOf(Key.Plus,Key.Equals,Key.NumPadAdd)
private val zoomOutKeys=setOf(Key.Minus,Key.NumPadSubtract)

private class StoryShortcuts {
    var zoom:(Float)->Unit = {}
}

internal class StoryCanvasState {
    val encounter = EncounterSelection()
    private var anchors:Map<Long,Rect> = emptyMap()
    private var extent=Offset.Zero
    fun rememberAnchors(points:Map<Long,Rect>,size:Offset) { anchors=points;extent=size }
    fun anchor(id:Long?):Offset {
        val center=anchors[id]?.center ?: return Offset(.5f,.5f)
        return Offset((center.x/extent.x.coerceAtLeast(1f)).coerceIn(0f,1f),
            (center.y/extent.y.coerceAtLeast(1f)).coerceIn(0f,1f))
    }
    var restored by mutableStateOf(false)
    var chapter by mutableStateOf<JsonObject?>(null)
    var origin by mutableStateOf<WorldBookmark?>(null)
        private set
    private var selectedScene by mutableStateOf<JsonObject?>(null)
    var scene:JsonObject?
        get()=selectedScene
        set(value) {
            if (value?.recordId()!=selectedScene?.recordId()) origin=null
            selectedScene=value
        }

    fun enterFromWorld(chapter:JsonObject,scene:JsonObject,from:WorldBookmark) {
        this.chapter=chapter
        arcId=chapter["arcId"]?.jsonPrimitive?.longOrNull
        this.scene=scene
        origin=from
    }

    var arcId by mutableStateOf<Long?>(null)
    var combatSource by mutableStateOf<String?>(null)
    private val boards = mutableMapOf<Pair<StoryKind,Long>,StoryLayout>()
    fun board(kind: StoryKind,parent: Long) = boards.getOrPut(kind to parent) { StoryLayout() }
}

internal class StoryLayout {
    val positions = mutableStateMapOf<Long,Offset>()
    val selected = mutableStateListOf<Long>()
    var multiple by mutableStateOf(false)
    var camera by mutableStateOf<BoardCamera?>(null)
    var inherited by mutableStateOf<PriorCamera?>(null)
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
    state:StoryCanvasState, kind: StoryKind, rows: List<JsonObject>, edges: List<JsonObject>, layout: StoryLayout, placement: StoryPlacement, saving: Boolean,
    inspect: (JsonObject) -> Unit, refs:BlockReferences, enter: (JsonObject) -> Unit, applySelection: (Set<Long>,String?) -> Unit,
    resize:(Long,Int)->Unit,
) {
    val busy = saving || placement.blocked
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
    var wire by remember(layout,rows) { mutableStateOf<StoryWire?>(null) }
    var editing by remember(layout) { mutableStateOf<StoryLink?>(null) }
    val links=remember(kind,edges) { edges.map { StoryLink.read(kind,it) } }
    editing?.let { edge -> LinkActions(edge,rows.associate { it.recordId() to it.recordTitle() },placement) { editing=null } }
    var moving by remember(layout) { mutableStateOf<Long?>(null) }
    val focus = remember { FocusRequester() }
    val shortcuts=remember(layout) { StoryShortcuts() }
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
    val workspaceFocus=LocalWorkspaceFocus.current
    LaunchedEffect(layout) {
        workspaceFocus()
        focus.requestFocus()
    }
    LaunchedEffect(nodes) {
        selection.removeAll { it !in nodes }
        positions.keys.toList().forEach { id ->
            if (id !in nodes || positions[id] == nodes[id]) positions.remove(id)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().background(colors.background)
        .onFocusChanged { if (!it.hasFocus) ctrl=false }
        .onPreviewKeyEvent { event ->
            ctrl = event.isCtrlPressed || event.isMetaPressed
            when {
                event.type != KeyEventType.KeyDown -> false
                selecting || deleting || editing!=null -> false
                event.key==Key.Escape -> {
                    if (moving!=null) positions.clear()
                    selection.clear()
                    layout.multiple=false
                    wire=null
                    moving=null
                    drag=null
                    box=null
                    epoch++
                    true
                }
                moving!=null || wire!=null || drag!=null || box!=null -> false
                !ctrl && !event.isAltPressed && (event.key==Key.Delete || event.key==Key.Backspace) &&
                    selection.count { it in nodes } in 1..200 && !busy -> {
                    deleting=true
                    true
                }
                !ctrl && !event.isAltPressed && event.key in zoomInKeys -> { shortcuts.zoom(1.15f);true }
                !ctrl && !event.isAltPressed && event.key in zoomOutKeys -> { shortcuts.zoom(1f/1.15f);true }
                event.key==Key.A && ctrl && !event.isAltPressed -> {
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
            return ratio to (Offset(left,if (kind!=StoryKind.Chapter) 10f else if (width < 560f) 70f else 62f) - Offset(x,y)*ratio)
        }
        val initial = remember(nodes,sizes,width,height) { fit(nodes,opening=true) }
        val screenCenter = Offset(width/2f,height/2f)
        val limits=remember(nodes,sizes,initial,screenCenter) {
            // The fitted opening is also a valid camera on very tall or narrow screens.
            val opening=(screenCenter-initial.second)/initial.first
            Rect(minOf(opening.x,nodes.values.minOf { it.x }-320f),minOf(opening.y,nodes.values.minOf { it.y }-240f),
                maxOf(opening.x,nodes.entries.maxOf { (id,p) -> p.x+sizes.getValue(id).x*2 }+320f),
                maxOf(opening.y,nodes.entries.maxOf { (id,p) -> p.y+sizes.getValue(id).y*2 }+240f))
        }
        fun clamp(offset:Offset,factor:Float):Offset {
            val point=(screenCenter-offset)/factor
            return screenCenter-Offset(point.x.coerceIn(limits.left,limits.right),
                point.y.coerceIn(limits.top,limits.bottom))*factor
        }
        val camera=layout.camera
        val zoom=camera?.scale ?: initial.first
        fun translation(view:BoardCamera) = clamp(screenCenter-view.center.offset()*view.scale,view.scale)
        fun setCamera(factor:Float,offset:Offset) {
            layout.camera=BoardCamera(factor,((screenCenter-clamp(offset,factor))/factor).point())
        }
        val previous=layout.inherited
        LaunchedEffect(layout,previous,width,height,placement.ready) {
            if (placement.ready && previous!=null && width>0f && height>0f && layout.camera==null) {
                setCamera(previous.scale,previous.pan.offset())
                layout.inherited=null
            }
        }
        val pan=camera?.let(::translation) ?: initial.second
        LaunchedEffect(layout,placement.ready,camera) {
            if (placement.ready && camera!=null) {
                delay(240)
                try { placement.storage.saveCamera(camera) }
                catch (error:Exception) { error.explanation() }
            }
        }
        val activePan by rememberUpdatedState(pan)
        val activeZoom by rememberUpdatedState(zoom)
        fun project(point: Offset) = (point * zoom + pan) * density
        fun transform(center: Offset, change: Offset, factor: Float) {
            if (drag!=null || moving!=null || wire!=null || ctrl) return
            val old = layout.camera?.scale ?: activeZoom
            val offset = layout.camera?.let(::translation) ?: activePan
            val next = (old*factor).coerceIn(.15f,3.2f)
            setCamera(next,center / density + (offset - center / density)*(next/old) + change/density)
        }
        fun zoomBy(factor:Float) = transform(Offset(width,height)*(.5f*density),Offset.Zero,factor)
        SideEffect { shortcuts.zoom=::zoomBy }
        val cards=nodes.mapValues { (id,origin) ->
            val start=project(positions[id] ?: origin)
            Rect(start,start+sizes.getValue(id)*(2f*density*zoom))
        }
        SideEffect { state.rememberAnchors(cards,Offset(width*density,height*density)) }
        val curves=remember(cards,links) { links.associateWith { storyCurve(cards.getValue(it.from),cards.getValue(it.to)) } }
        val hit=wire?.target(cards)
        fun connect(draft:StoryWire) {
            draft.draft(cards)?.let { next -> placement.link(draft.replacing,next) {} }
        }
        Box(Modifier.fillMaxSize().pointerInput(layout,width,height,nodes) {
            detectTransformGestures { center,delta,factor,_ -> transform(center,delta,factor) }
        }.pointerInput(layout,width,height,nodes,sizes,ctrl,epoch) {
            if (ctrl) {
                var origin = Offset.Zero
                var initialIds = emptySet<Long>()
                detectDragGestures(
                    onDragStart = { origin = it; initialIds=selection.toSet();layout.multiple = true },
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
            Canvas(Modifier.fillMaxSize().storyEdges(curves,epoch,!busy && !ctrl && !layout.multiple,
                { wire=it },::connect,{ editing=it })) {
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
                for ((edge,curve) in curves) if (edge!=wire?.replacing)
                    drawStoryCurve(curve,colors.highlight.copy(alpha=.86f),edge.both)
                wire?.curve(cards)?.let { preview ->
                    drawStoryCurve(preview,if (hit!=null) colors.success else colors.highlight,wire?.replacing?.both==true)
                }
            }
            for ((edge,curve) in curves) if (edge!=wire?.replacing) key(edge.id) {
                EdgeLabel(edge,curve) { if (!busy) editing=edge }
            }
            rows.forEach { row ->
                val id = row.recordId()
                val middle=sizes.getValue(id)
                val center = project((positions[id] ?: nodes.getValue(id))+middle)
                if (moving!=id && (center.x + middle.x*density*zoom < 0 || center.x-middle.x*density*zoom > width*density ||
                    center.y + middle.y*density*zoom < 0 || center.y-middle.y*density*zoom > height*density)) return@forEach
                key(id) {
                    var focused by remember(id) { mutableStateOf(false) }
                    fun activate() {
                        if (ctrl) layout.multiple=true
                        layout.choose(id)
                        if (!layout.multiple) inspect(row)
                    }
                    val control = Modifier.semantics {
                        contentDescription = row.recordTitle()
                        onClick { if (busy) false else { activate();true } }
                    }.offset { IntOffset((center.x-middle.x*density).roundToInt(),
                        (center.y-middle.y*density).roundToInt()) }
                        .wrapContentSize(Alignment.TopStart,unbounded=true)
                        .requiredSize((middle.x*2).dp,(middle.y*2).dp)
                        .graphicsLayer { scaleX = zoom; scaleY = zoom }
                        .onFocusChanged { focused=it.isFocused }
                        .onKeyEvent { event ->
                            if (!busy && (event.key==Key.Enter || event.key==Key.NumPadEnter) && event.type==KeyEventType.KeyDown) {
                                activate()
                                true
                            } else false
                        }
                        .focusable(enabled=!busy)
                        .then(if (focused) Modifier.border(2.dp,colors.highlight,MaterialTheme.shapes.medium) else Modifier)
                        .pointerInput(id,busy,nodes,ctrl,epoch,width,height) {
                            if (busy || ctrl) return@pointerInput
                            awaitEachGesture {
                                val down=awaitFirstDown(requireUnconsumed=false)
                                var first=Offset.Zero
                                val start=if (down.type==PointerType.Mouse) {
                                    awaitTouchSlopOrCancellation(down.id) { change,over ->
                                        first=over;change.consume()
                                    }
                                } else awaitLongPressOrCancellation(down.id)
                                if (start==null) return@awaitEachGesture
                                if (id !in selection) { selection.clear();selection.add(id) }
                                if (selection.size>200) { selecting=true;return@awaitEachGesture }
                                setCamera(activeZoom,activePan)
                                moving=id
                                fun shift(delta:Offset) {
                                    for (member in selection) {
                                        val old=positions[member] ?: nodes[member] ?: continue
                                        positions[member]=old+delta/density
                                    }
                                }
                                var submitted=false
                                try {
                                    shift(first)
                                    val ended=drag(start.id) { change ->
                                        shift(change.positionChange())
                                        change.consume()
                                    }
                                    if (ended && moving==id) {
                                        val changes=positions.mapNotNull { (member,point) ->
                                            val original=nodes[member] ?: return@mapNotNull null
                                            if (original==point) null else BoardShift(member,original.point(),point.point())
                                        }
                                        if (changes.isNotEmpty()) {
                                            placement.save(BoardMove(changes))
                                            submitted=true
                                        }
                                    }
                                } finally {
                                    if (!submitted) positions.clear()
                                    moving=null
                                }
                            }
                        }.pointerInput(id,layout,row,busy) {
                            if (busy) return@pointerInput
                            detectTapGestures(
                                onTap = { activate() },
                                onDoubleTap = { enter(row) },
                            )
                        }
                    if (kind==StoryKind.Block) {
                        BlockCard(row,refs,id in selection || hit==id,control)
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
                                            setCamera(zoom,pan)
                                        }
                                        drag=BlockSizePreview(id,value)
                                    }
                                },save={ resize(id,it) })
                        }
                    } else StoryNode(row,kind,id in selection || hit==id,control,zoom)
                    if (!busy && !ctrl && !layout.multiple && rows.size>1 && moving==null && drag==null &&
                        cards.getValue(id).width>76f*density) {
                        LinkPort(id,row.recordTitle(),cards.getValue(id),kind==StoryKind.Block,epoch,{ wire=it },::connect) { inspect(row) }
                    }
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
            ShareTextButton({ zoomBy(.8f) }) { Text("−") }
            ShareTextButton({
                val (factor,start) = fit(nodes+positions)
                setCamera(factor,start)
            }) { Text("Вписать") }
            ShareTextButton({ zoomBy(1.25f) }) { Text("+") }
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
