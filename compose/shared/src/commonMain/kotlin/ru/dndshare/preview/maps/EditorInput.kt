package ru.dndshare.preview.maps

import androidx.compose.foundation.gestures.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.*
import ru.dndshare.client.maps.*

internal class PanKeys {
    private val held=mutableSetOf<Key>()
    var moving by mutableStateOf(false)
        private set
    var impulse=Offset.Zero
        private set

    private fun axis(key:Key)=when(key) {
        Key.DirectionLeft -> Offset(1f,0f)
        Key.DirectionRight -> Offset(-1f,0f)
        Key.DirectionUp -> Offset(0f,1f)
        Key.DirectionDown -> Offset(0f,-1f)
        else -> Offset.Zero
    }
    fun direction()=held.fold(Offset.Zero) { value,key -> value+axis(key) }
    fun clear() { held.clear();moving=false;impulse=Offset.Zero }
    fun handle(e:KeyEvent):Boolean {
        if (axis(e.key)==Offset.Zero) return false
        if (e.type==KeyEventType.KeyUp) return held.remove(e.key)
        if (e.type!=KeyEventType.KeyDown || e.isAltPressed || e.isMetaPressed || e.isCtrlPressed) return false
        if (held.add(e.key) && !moving) {
            moving=true
            impulse=axis(e.key)
        }
        return true
    }
}

/** Integrate acceleration against elapsed frame time. Auto-repeat is irrelevant. */
@Composable
internal fun PanMotion(keys:PanKeys,move:(Offset)->Unit) {
    val latest by rememberUpdatedState(move)
    val density=LocalDensity.current.density
    LaunchedEffect(keys,keys.moving,density) {
        if (!keys.moving) return@LaunchedEffect
        var velocity=keys.impulse*75f
        var last=withFrameNanos { it }
        while (keys.moving) {
            val now=withFrameNanos { it }
            val dt=((now-last)/1_000_000_000f).coerceIn(0f,.04f)
            last=now
            val vector=keys.direction()
            val target=vector*(300f/max(1f,vector.getDistance()))
            val rate=if (vector==Offset.Zero) 26f else 18f
            velocity+=(target-velocity)*(1f-exp(-rate*dt))
            if (target==Offset.Zero && velocity.getDistance()<3f) { keys.clear();break }
            latest(velocity*(dt*density))
        }
    }
}

internal class ShelfDrag {
    var bounds:LayoutCoordinates?=null
    var camera:MapCamera?=null
    var model by mutableStateOf<TileModel?>(null)
        private set
    var cell by mutableStateOf<GridCell?>(null)
        private set

    fun start(value:TileModel) { model=value;cell=null }
    fun cancel() { model=null;cell=null }
    fun track(window:Offset) {
        val surface=bounds?.takeIf { it.isAttached }
        val point=surface?.windowToLocal(window)
        cell=if (point==null || point.x<0 || point.y<0 || point.x>=surface.size.width ||
            point.y>=surface.size.height) null else camera?.cell(point.x,point.y)
    }
}

/** Only an initial horizontal movement captures the pointer. The list
 * retains vertical scrolling and a regular click still selects the brush. */
internal fun Modifier.dragModel(model:TileModel,drag:ShelfDrag?,drop:((TileModel,GridCell)->Unit)?):Modifier {
    if (drag==null || drop==null) return this
    return composed {
        var row by remember { mutableStateOf<LayoutCoordinates?>(null) }
        val commit by rememberUpdatedState(drop)
        onGloballyPositioned { row=it }.pointerInput(model,drag) {
            awaitEachGesture {
                val down=awaitFirstDown(requireUnconsumed=false)
                var armed=false
                try {
                    while (true) {
                        val event=awaitPointerEvent()
                        val pointer=event.changes.singleOrNull() ?: break
                        if (pointer.id!=down.id || pointer.isConsumed) break
                        val delta=pointer.position-down.position
                        if (!armed) {
                            if (!pointer.pressed) break
                            if (abs(delta.y)>viewConfiguration.touchSlop && abs(delta.y)>abs(delta.x)) break
                            if (abs(delta.x)<viewConfiguration.touchSlop) continue
                            armed=true
                            drag.start(model)
                        }
                        if (drag.model!=model) break
                        pointer.consume()
                        val coords=row?.takeIf { it.isAttached } ?: break
                        drag.track(coords.localToWindow(pointer.position))
                        if (!pointer.pressed) {
                            if (event.type==PointerEventType.Release) drag.cell?.let { commit(model,it) }
                            break
                        }
                    }
                } finally { if (armed) drag.cancel() }
            }
        }
    }
}

internal fun Modifier.cameraKeys(
    keys:PanKeys,editor:EditorActions?,moving:ModelDrag,tool:DecalTool,cancelView:()->Boolean,
):Modifier=onFocusChanged { if (!it.hasFocus) keys.clear() }.onPreviewKeyEvent { e ->
    val escape=e.type==KeyEventType.KeyDown && e.key==Key.Escape
    when {
        moving.preview!=null && escape -> { moving.cancel();true }
        moving.preview!=null -> false
        editor!=null && keys.handle(e) -> true
        e.type!=KeyEventType.KeyDown -> false
        escape && editor?.state?.drag?.model!=null -> { editor.state.drag.cancel();true }
        escape && (tool.drag!=null || tool.placing) -> { tool.cancel();true }
        e.key==Key.R && tool.placing -> { tool.rotation=(tool.rotation+15)%360;true }
        editor==null -> false
        editor.handle(e) -> true
        e.isCtrlPressed || e.isMetaPressed || e.isAltPressed -> false
        escape -> cancelView()
        else -> false
    }
}

internal class CameraMouse {
    var orbit=false
    var pan=false
}

internal fun Modifier.cameraMouse(
    mouse:CameraMouse,editor:EditorCanvasState?,tool:DecalTool,moving:ModelDrag,zoom:(Offset,Float)->Unit,
):Modifier {
    if (editor==null) return this
    return composed {
        val wheel by rememberUpdatedState(zoom)
        pointerInput(editor,tool) {
            awaitPointerEventScope {
                while (true) {
                    val event=awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type==PointerEventType.Press || event.type==PointerEventType.Move) {
                        mouse.orbit=event.buttons.isSecondaryPressed || event.keyboardModifiers.isShiftPressed
                        mouse.pan=event.buttons.isTertiaryPressed || event.keyboardModifiers.isAltPressed
                    }
                    if (event.type!=PointerEventType.Scroll || tool.drag!=null || editor.drag.model!=null ||
                        moving.preview!=null) continue
                    val change=event.changes.firstOrNull() ?: continue
                    val amount=change.scrollDelta.y
                    if (amount!=0f) {
                        change.consume()
                        wheel(change.position,if (amount<0f) 1.12f else 1f/1.12f)
                    }
                }
            }
        }
    }
}
