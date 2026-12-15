package ru.dndshare.preview.maps

import androidx.compose.foundation.gestures.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.*
import kotlinx.serialization.json.JsonObject
import kotlin.math.*
import ru.dndshare.client.maps.*

internal class ModelDrag {
    var epoch by mutableIntStateOf(0)
        private set
    var preview by mutableStateOf<MovePreview?>(null)
    fun cancel() { preview=null;epoch++ }
}

internal data class MovePreview(val move:ModelMove,val delta:GridCell?,val error:String?) {
    val valid get()=delta!=null && error==null
    val hint get()=when {
        delta==null -> "Вне карты · отпустите для отмены"
        error!=null -> error
        else -> "Перенос · "+(move.origin.x+delta.x+1)+" × "+(move.origin.y+delta.y+1)
    }
}

internal fun Scene.touched(point:Offset,frame:RenderedScene?,shot:MapCamera):Piece? {
    if (frame!=null) {
        val x=floor(point.x*frame.frame.width/shot.viewWidth).toInt()
        val y=floor(point.y*frame.frame.height/shot.viewHeight).toInt()
        if (frame.frame.decalAt(x,y)!=null) return null
        return pieces.getOrNull(frame.frame.owner(x,y) ?: return null)
    }
    val cell=shot.cell(point.x,point.y) ?: return null
    return pieces.lastOrNull { piece ->
        if (piece.key=="objects") floor(piece.centerX).toInt()==cell.x && floor(piece.centerY).toInt()==cell.y
        else cell.x>=piece.x && cell.x<piece.x+piece.width && cell.y>=piece.y && cell.y<piece.y+piece.height
    }
}

internal fun Modifier.moveModels(
    drag:ModelDrag,enabled:Boolean,doc:JsonObject,models:Map<String,TileModel>,
    view:MapCamera,scene:Scene,frame:RenderedScene?,commands:EditorActions?,
):Modifier {
    if (commands==null) return this
    // Keep this pointer node installed while a decal starts dragging.
    // Removing a preceding handler would restart the held decal gesture.
    return composed {
        val available by rememberUpdatedState(enabled)
        val latest by rememberUpdatedState(commands)
        val camera by rememberUpdatedState(view)
        val shown by rememberUpdatedState(scene)
        val rendered by rememberUpdatedState(frame)
        pointerInput(drag,drag.epoch,doc,models) {
            awaitEachGesture {
                val down=awaitFirstDown(requireUnconsumed=false)
                if (currentEvent.keyboardModifiers.isCtrlPressed || currentEvent.keyboardModifiers.isMetaPressed || !available || currentEvent.buttons.isSecondaryPressed || currentEvent.buttons.isTertiaryPressed ||
                    currentEvent.keyboardModifiers.isShiftPressed) return@awaitEachGesture
                val shot=camera
                val hit=shown.touched(down.position,rendered,shot) ?: return@awaitEachGesture
                val pressed=awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                if (shot!=camera || !available) return@awaitEachGesture
                pressed.consume()
                val move=try { ModelMove(doc,models,hit.key,hit.id) }
                    catch (_:IllegalArgumentException) { return@awaitEachGesture }
                    catch (_:NoSuchElementException) { return@awaitEachGesture }
                var candidate=MovePreview(move,GridCell(0,0),null)
                drag.preview=candidate
                try {
                    while (true) {
                        val event=awaitPointerEvent(PointerEventPass.Initial)
                        val point=event.changes.singleOrNull() ?: break
                        if (point.id!=pressed.id || point.isConsumed || camera!=shot || drag.preview==null) break
                        point.consume()
                        val shift=point.position-down.position
                        val delta=shot.gridDelta(down.position.x,down.position.y,shift.x,shift.y)
                        if (delta!=candidate.delta) {
                            val problem=if (delta==null) null else try { move.patch(delta);null }
                                catch (e:IllegalArgumentException) { e.message ?: "Недоступная клетка" }
                            candidate=MovePreview(move,delta,problem)
                            drag.preview=candidate
                        }
                        if (!point.pressed) {
                            if (event.type==PointerEventType.Release && candidate.valid && delta!=null &&
                                (delta.x!=0 || delta.y!=0)) latest.move(move,delta)
                            break
                        }
                    }
                } finally { drag.preview=null }
            }
        }
    }
}

internal fun DrawScope.drawMove(preview:MovePreview,camera:MapCamera) {
    val delta=preview.delta ?: return
    val size=preview.move.span
    val start=preview.move.origin
    val x=(start.x+delta.x).toFloat()
    val y=(start.y+delta.y).toFloat()
    val points=listOf(camera.project(x,y),camera.project(x+size.x,y),
        camera.project(x+size.x,y+size.y),camera.project(x,y+size.y))
    val path=Path()
    path.moveTo(points.first().x,points.first().y)
    for (p in points.drop(1)) path.lineTo(p.x,p.y)
    path.close()
    val color=if (preview.valid) Color(0xff60dba2) else Color(0xffff6e80)
    drawPath(path,color.copy(alpha=.36f))
    drawPath(path,color,style=Stroke(2.5f*density))
}
