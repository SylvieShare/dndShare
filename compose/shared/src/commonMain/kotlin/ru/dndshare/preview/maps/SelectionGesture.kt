package ru.dndshare.preview.maps

import androidx.compose.foundation.gestures.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.*
import kotlinx.serialization.json.JsonObject
import ru.dndshare.client.maps.*

internal class SelectionState {
    val transform=GroupTransform()
    var active by mutableStateOf(false)
    var chosen by mutableStateOf(ModelSelection())
    var box by mutableStateOf<Rect?>(null)
    var operation by mutableStateOf("")
    var dialog by mutableStateOf("")
    var epoch by mutableIntStateOf(0)
        private set
    fun reset() {
        active=false
        chosen=ModelSelection()
        box=null
        dialog=""
        operation=""
        epoch++
    }
    fun cancel() {
        if (operation.isNotEmpty() || box!=null) {
            operation=""
            box=null
            epoch++
        } else reset()
    }
    val modal get()=dialog.isNotEmpty() || operation.isNotEmpty()
}

/** Test the eight projected corners of each tile against the screen-space
 * marquee. No object is selected through an opaque model by a single tap. */
private fun Piece.inRegion(view:MapCamera,r:Rect):Boolean {
    var left=Float.POSITIVE_INFINITY
    var top=left
    var right=-left
    var bottom=right
    for (i in 0..7) {
        val p=view.project(if(i and 1==0)x else x+width,if (i and 2==0)y else y+height,if(i and 4==0)base else this.top)
        left=minOf(left,p.x);right=maxOf(right,p.x)
        top=minOf(top,p.y);bottom=maxOf(bottom,p.y)
    }
    return r.left<=right && r.top<=bottom && r.right>=left && r.bottom>=top
}

internal fun Modifier.selectModels(
    commands:EditorActions?,canSelect:Boolean,document:JsonObject,camera:MapCamera,scene:Scene,frame:RenderedScene?,
):Modifier {
    if (commands==null) return this
    val state=commands.state.selection
    return composed {
        val enabled by rememberUpdatedState(canSelect)
        val current by rememberUpdatedState(commands)
        val view by rememberUpdatedState(camera)
        val pieces by rememberUpdatedState(scene)
        val image by rememberUpdatedState(frame)
        pointerInput(state,state.epoch,document) {
            awaitEachGesture {
                val down=awaitFirstDown(requireUnconsumed=true,pass=PointerEventPass.Initial)
                val modifiers=currentEvent.keyboardModifiers
                val additive=modifiers.isCtrlPressed || modifiers.isMetaPressed
                if (!enabled || (!state.active && !additive) || modifiers.isShiftPressed || modifiers.isAltPressed ||
                    currentEvent.buttons.isSecondaryPressed || currentEvent.buttons.isTertiaryPressed) return@awaitEachGesture
                val shot=view
                val start=down.position
                val original=state.chosen
                down.consume()
                try {
                    while (true) {
                        val event=awaitPointerEvent(PointerEventPass.Initial)
                        val p=event.changes.singleOrNull() ?: break
                        if (!enabled || shot!=view || p.isConsumed || down.id!=p.id) break
                        p.consume()
                        val end=p.position
                        if ((end-start).getDistance()>=5.dp.toPx() && state.operation.isEmpty()) {
                            state.box=Rect(minOf(start.x,end.x),minOf(start.y,end.y),maxOf(start.x,end.x),maxOf(start.y,end.y))
                        }
                        if (p.pressed) continue
                        if (event.type!=PointerEventType.Release || end.x !in 0f..<shot.viewWidth ||
                            end.y !in 0f..<shot.viewHeight) break
                        val region=state.box
                        if (state.operation.isNotEmpty()) {
                            shot.cell(end.x,end.y)?.let { current.destination(it) }
                            break
                        }
                        val next=if (region!=null) {
                            val ids=pieces.pieces.asSequence().filter { it.key=="tiles" && it.inRegion(shot,region) }
                                .map { it.id }.toSet()
                            if (additive) original.copy(tiles=original.tiles+ids) else ModelSelection(ids)
                        } else {
                            val hit=pieces.touched(end,image,shot)
                            if (hit!=null) original.toggle(hit.key,hit.id) else original
                        }
                        state.chosen=next.visible(document)
                        state.active=true
                        break
                    }
                } finally { state.box=null }
            }
        }
    }
}

internal fun DrawScope.drawSelection(state:SelectionState,scene:Scene,camera:MapCamera) {
    val chosen=state.chosen
    val tint=Color(0xffb39cff)
    if (chosen.size>0) {
        val path=Path()
        for (piece in scene.pieces) {
            if (!chosen.includes(piece.key,piece.id)) continue
            val h=piece.top
            val a=camera.project(piece.x,piece.y,h)
            val b=camera.project(piece.x+piece.width,piece.y,h)
            val c=camera.project(piece.x+piece.width,piece.y+piece.height,h)
            val d=camera.project(piece.x,piece.y+piece.height,h)
            path.moveTo(a.x,a.y);path.lineTo(b.x,b.y);path.lineTo(c.x,c.y);path.lineTo(d.x,d.y);path.close()
        }
        drawPath(path,tint.copy(alpha=.20f))
        drawPath(path,tint,style=Stroke(1.6f*density))
    }
    state.box?.let { box ->
        drawRect(tint.copy(alpha=.16f),box.topLeft,box.size)
        drawRect(tint,box.topLeft,box.size,style=Stroke(1.5f*density))
    }
}
