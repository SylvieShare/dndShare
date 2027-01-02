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
import androidx.compose.ui.input.key.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import ru.dndshare.client.character.*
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

@Composable
internal fun AtlasCanvas(
    atlas:Atlas,active:String?,modifier:Modifier,book:CampaignBook,placing:Boolean,
    cancel:()->Unit,select:(String)->Unit,editor:StopEditor?,closeEditor:()->Unit,tap:(Offset,AtlasMarker?,Boolean)->Unit,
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
    var drag by remember { mutableStateOf<String?>(null) }
    var cursor by remember { mutableStateOf<Offset?>(null) }
    var hover by remember { mutableStateOf<Offset?>(null) }
    var continuing by remember { mutableStateOf(false) }
    var suppressed by remember { mutableStateOf(false) }
    var bend by remember { mutableStateOf<LegHit?>(null) }
    var selected by remember(placing) { mutableStateOf<Triple<String,String,String>?>(null) }
    var control by remember(placing) { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var epoch by remember { mutableIntStateOf(0) }
    val focus=remember { FocusRequester() }
    val click by rememberUpdatedState(tap)
    val currentAtlas by rememberUpdatedState(atlas)
    val currentBook by rememberUpdatedState(book)
    val editable by rememberUpdatedState(book.ready)
    val labels=rememberTextMeasurer()
    val style=MaterialTheme.typography.labelSmall.copy(color=Color.White)
    fun zoomAt(next:Float,center:Offset) {
        val old=zoom
        zoom=next.coerceIn(.25f,16f)
        pan+=(center-Offset(viewport.width/2f,viewport.height/2f)-pan)*(1f-zoom/old)
    }
    fun clear() { drag=null;bend=null;cursor=null }
    Box(modifier.background(Share.colors.header).clipToBounds()) {
        Loaded(image) { bitmap ->
            val frame=AtlasFrame(viewport,bitmap,zoom,pan)
            val layout by rememberUpdatedState(frame)
            val markers=remember(atlas,active) { atlas.markers(active) }
            val paths=remember(atlas,active,bitmap) { atlas.lines(active,bitmap,null,null,null,null) }
            val currentPaths by rememberUpdatedState(paths)
            val currentMarkers by rememberUpdatedState(markers)
            val leg=paths.firstOrNull { it.leg.key==selected && it.leg.route==active }?.leg
            val hovered=if (placing || continuing || drag!=null || bend!=null) null else hover?.let {
                frame.segmentAt(paths,it,LocalDensity.current.density*12f)?.leg
            }
            val shown=if (drag!=null) leg else hovered ?: leg
            val handles=shown?.entries.orEmpty().filter { it.flag("control") }
            val currentHandles by rememberUpdatedState(handles)
            val unit=frame.unit(LocalDensity.current.density)
            val radius by rememberUpdatedState(max(16*LocalDensity.current.density,19*unit))
            fun hit(p:Offset)=currentMarkers.minByOrNull { (layout.position(it.point)-p).getDistance() }
                ?.takeIf { (layout.position(it.point)-p).getDistance()<=radius }
            val extension=hover?.takeIf { continuing && !suppressed && !placing && drag==null && bend==null }?.let {
                val point=hit(it)?.point
                if (active!=null && point!=null && !atlas.canVisit(active,point.text("id"))) null
                else frame.normalized(if (point!=null) frame.position(point) else it)
            }
            val drawLines=if (cursor==null && extension==null) paths else atlas.lines(active,bitmap,drag,cursor,bend,extension)
            val selectedControl=leg?.entries?.find { it.flag("control") && it.text("id")==control }
            val center=Offset(viewport.width/2f,viewport.height/2f)
            fun clearBends() {
                if (leg!=null && leg.entries.size>2) book.save(atlas.source) { atlas.clearBends(leg) }
                menu=false;control=null
            }
            Canvas(Modifier.fillMaxSize().padding(bottom=48.dp).onSizeChanged { viewport=it }
                .focusRequester(focus).onFocusChanged { if (!it.hasFocus) { continuing=false;hover=null } }
                .onPreviewKeyEvent { e ->
                    val shortcut=e.isCtrlPressed || e.isMetaPressed
                    continuing=shortcut
                    if (!shortcut) suppressed=false
                    if (e.type!=KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when(e.key) {
                        Key.Escape -> { epoch++;clear();selected=null;control=null;menu=false;suppressed=shortcut;cancel() }
                        Key.Plus,Key.Equals -> zoomAt(zoom*1.4f,center)
                        Key.Minus -> zoomAt(zoom/1.4f,center)
                        Key.Tab -> {
                            val routes=paths.filter { it.leg.route==active }
                            val index=routes.indexOfFirst { it.leg.key==selected }
                            val next=if (e.isShiftPressed) (if(index<0) routes.lastIndex else index-1) else index+1
                            val target=routes.getOrNull(next) ?: return@onPreviewKeyEvent false
                            hover=null;selected=target.leg.key;control=null
                        }
                        Key.Enter,Key.Spacebar -> {
                            if (leg==null) return@onPreviewKeyEvent false
                            control=leg.entries.firstOrNull { it.flag("control") }?.text("id")
                        }
                        Key.F10 -> if(e.isShiftPressed && leg!=null) menu=true else return@onPreviewKeyEvent false
                        Key.Delete,Key.Backspace -> if(selectedControl!=null && editable) {
                            book.save(atlas.source) { atlas.remove(leg.route,selectedControl.text("id")) }
                            control=null
                        } else return@onPreviewKeyEvent false
                        Key.DirectionLeft,Key.DirectionRight,Key.DirectionUp,Key.DirectionDown -> {
                            if (selectedControl==null || !editable) return@onPreviewKeyEvent false
                            val step=if(e.isShiftPressed) 10f else 1f
                            val delta=when (e.key) {
                                Key.DirectionLeft -> Offset(-step,0f)
                                Key.DirectionRight -> Offset(step,0f)
                                Key.DirectionUp -> Offset(0f,-step)
                                else -> Offset(0f,step)
                            }
                            frame.normalized(frame.position(selectedControl)+delta)?.let { pos ->
                                book.save(atlas.source) { atlas.move(selectedControl.text("id"),pos.x,pos.y) }
                            }
                        }
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                }.focusable()
                .pointerInput(bitmap,atlas,active) {
                    awaitPointerEventScope {
                        while(true) {
                            val e=awaitPointerEvent(PointerEventPass.Initial)
                            val pointer=e.changes.firstOrNull() ?: continue
                            if(e.type==PointerEventType.Scroll) {
                                zoomAt(zoom*exp(-pointer.scrollDelta.y.coerceIn(-4f,4f)*.16f),pointer.position)
                                pointer.consume()
                            }
                            if(e.type==PointerEventType.Exit) hover=null
                            if(e.type==PointerEventType.Move || e.type==PointerEventType.Enter) {
                                hover=pointer.position
                                continuing=e.keyboardModifiers.isCtrlPressed || e.keyboardModifiers.isMetaPressed
                                if (!continuing) suppressed=false
                            }
                            if (e.type==PointerEventType.Press && e.buttons.isSecondaryPressed && editable) {
                                val part=layout.segmentAt(paths,pointer.position,12.dp.toPx())
                                if (part!=null) {
                                    select(part.leg.route);selected=part.leg.key;menu=true;pointer.consume()
                                }
                            }
                        }
                    }
                }
                .pointerInput(atlas.source.text("id"),placing,epoch) {
                    try {
                        awaitEachGesture {
                            val down=awaitFirstDown(requireUnconsumed=false)
                            val originalAtlas=currentAtlas
                            val originalPaths=currentPaths
                            focus.requestFocus()
                            val keys=currentEvent.keyboardModifiers
                            val panOnly=keys.isAltPressed || currentEvent.buttons.isTertiaryPressed
                            val quick=!suppressed && (keys.isCtrlPressed || keys.isMetaPressed)
                            val canEdit=editable && !panOnly && !currentEvent.buttons.isSecondaryPressed
                            val target=if(canEdit) hit(down.position) else null
                            val handle=if(canEdit && target==null && !placing && !quick)
                                currentHandles.minByOrNull { (layout.position(it)-down.position).getDistance() }
                                    ?.takeIf { (layout.position(it)-down.position).getDistance()<=14.dp.toPx() } else null
                            if (handle!=null) {
                                val owner=originalPaths.firstOrNull { handle in it.leg.entries }?.leg
                                if (owner!=null) { select(owner.route);selected=owner.key;control=handle.text("id") }
                            }
                            val node=target?.point ?: handle
                            val line=if (canEdit && node==null && !placing && !quick)
                                layout.segmentAt(originalPaths,down.position,12.dp.toPx()) else null
                            var transformed=false
                            var multi=false
                            try {
                                while(true) {
                                    val event=awaitPointerEvent()
                                    if (event.changes.any { it.isConsumed }) break
                                    val pointer=event.changes.firstOrNull { it.id==down.id }
                                    if (event.changes.count { it.pressed }>1) { multi=true;clear() }
                                    if (event.changes.none { it.pressed }) {
                                        if (!multi && canEdit && pointer?.changedToUp()==true) {
                                            val pos=cursor
                                            when {
                                                transformed && pos!=null && node!=null && drag!=null ->
                                                    currentBook.saveGeometry(originalAtlas.source,{
                                                        originalAtlas.move(node.text("id"),pos.x,pos.y)
                                                    })
                                                transformed && pos!=null && line!=null && bend!=null -> {
                                                    currentBook.saveGeometry(originalAtlas.source,{
                                                        originalAtlas.bend(line.leg.route,line.before,pos.x,pos.y)
                                                    }) {
                                                        select(line.leg.route);selected=line.leg.key
                                                        control=it.value.jsonObject.text("id")
                                                    }
                                                }
                                                transformed || !editable || originalAtlas!==currentAtlas -> Unit
                                                handle!=null -> control=handle.text("id")
                                                line!=null -> {
                                                    select(line.leg.route);selected=line.leg.key;control=null
                                                    menu=pointer.uptimeMillis-down.uptimeMillis>=viewConfiguration.longPressTimeoutMillis
                                                }
                                                else -> {
                                                    selected=null;control=null
                                                    layout.normalized(pointer.position)?.let { click(it,target,quick) }
                                                }
                                            }
                                            pointer.consume()
                                        }
                                        break
                                    }
                                    val pos=pointer?.position ?: down.position
                                    if(multi || (pos-down.position).getDistance()>viewConfiguration.touchSlop) transformed=true
                                    if(transformed) {
                                        when {
                                            !multi && node!=null && !placing && !quick && currentBook.canFinishGeometry -> {
                                                drag=node.text("id")
                                                cursor=layout.normalized(layout.position(node)+pos-down.position)
                                            }
                                            !multi && line!=null && currentBook.canFinishGeometry -> {
                                                bend=line;cursor=layout.normalized(pos)
                                            }
                                            else -> {
                                                val pivot=event.calculateCentroid(useCurrent=false)
                                                if (pivot.isSpecified) zoomAt(zoom*event.calculateZoom(),pivot)
                                                pan+=event.calculatePan()
                                            }
                                        }
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                            } finally { clear() }
                        }
                    } finally { clear() }
                }) { drawAtlas(frame,drawLines,markers,shown,drag,cursor,labels,style,active) }
            AtlasParty(book,atlas,frame,drag,cursor)
            if (editor!=null) StopPanel(book,atlas,editor,closeEditor) {
                val point=atlas.points.find { it.text("id")==editor.id }?.let(atlas::resolve)
                if (point!=null) Box(Modifier.fillMaxWidth().height(132.dp).clipToBounds().background(Share.colors.header)) {
                    Canvas(Modifier.fillMaxSize()) {
                        val bounds=IntSize(size.width.roundToInt(),size.height.roundToInt())
                        val scaled=frame.scale*2
                        val shift=Offset((.5f-point.decimal("x"))*bitmap.width*scaled,
                            (.5f-point.decimal("y"))*bitmap.height*scaled)
                        val crop=AtlasFrame(bounds,bitmap,scaled/min(size.width/bitmap.width,size.height/bitmap.height),shift)
                        drawAtlas(crop,paths,markers,null,null,null,labels,style,active,unit)
                    }
                    Text("×2",Modifier.align(Alignment.TopEnd).background(Share.colors.popup).padding(5.dp))
                }
            }
            if (menu && leg!=null) ActionMenu(onDismissRequest={ menu=false },title={ ShareHeading("Участок маршрута") },
                text={ ShareTextButton(::clearBends,enabled=book.ready && leg.entries.size>2) { Text("Удалить промежуточные точки") } },
                confirmButton={ ShareTextButton({ menu=false }) { Text("Закрыть") } })
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Share.colors.surface),
                horizontalArrangement=Arrangement.Center) {
                ShareTextButton({ zoomAt(zoom/1.4f,center) }) { Text("−") }
                ShareTextButton({ zoom=1f;pan=Offset.Zero }) { Text("Вписать") }
                ShareTextButton({ zoomAt(zoom*1.4f,center) }) { Text("+") }
                if (leg!=null) ShareTextButton({ menu=true }) { Text("Участок") }
            }
        }
    }
}

@Composable
private fun AtlasParty(book:CampaignBook,atlas:Atlas,frame:AtlasFrame,drag:String?,cursor:Offset?) {
    val players=remember(book.view.participants) { book.view.participants.associateBy { it["charId"].referenceId() } }
    for (route in atlas.routes) {
        val members=route["playerIds"].arrayValue().mapNotNull { players[it.referenceId()] }
        if (members.isEmpty()) continue
        val point=route.rows("points").lastOrNull()?.let(atlas::resolve) ?: continue
        val position=if (point.text("id")==drag && cursor!=null)
            Offset(frame.origin.x+cursor.x*frame.pixels.width,frame.origin.y+cursor.y*frame.pixels.height)
            else frame.position(point)
        if (position.x !in 0f..frame.bounds.width.toFloat() || position.y !in 0f..frame.bounds.height.toFloat()) continue
        val previous=route.rows("points").dropLast(1).lastOrNull()?.let(atlas::resolve)?.let(frame::position)
        var labelSize by remember(route.text("id")) { mutableStateOf(IntSize.Zero) }
        Row(Modifier.onSizeChanged { labelSize=it }.offset {
            val gap=22.dp.roundToPx()
            val x=position.x.roundToInt()
            val y=position.y.roundToInt()
            val left=x-labelSize.width-gap
            val right=x+gap
            val preferLeft=previous!=null && previous.x>position.x
            val maxX=frame.bounds.width-labelSize.width
            val offset=when {
                preferLeft && left>=0 -> left
                !preferLeft && right<=maxX -> right
                else -> (x-labelSize.width/2).coerceIn(0,maxX.coerceAtLeast(0))
            }
            val top=if (offset==left || offset==right) y-labelSize.height/2
                else if (y+gap+labelSize.height<=frame.bounds.height) y+gap else y-gap-labelSize.height
            IntOffset(offset,top)
        }
            .background(Share.colors.popup,MaterialTheme.shapes.small).padding(4.dp),
            verticalAlignment=Alignment.CenterVertically) {
            for (member in members.take(4)) Artwork(member.participantImage(),member.participantName(),Modifier.size(24.dp),character=true)
            if (members.size>4) Text("+"+(members.size-4))
            Text(route.text("name"),Modifier.padding(horizontal=4.dp).widthIn(max=120.dp),fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
    }
}
