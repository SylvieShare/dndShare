package ru.dndshare.preview.maps

import androidx.compose.foundation.gestures.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonObject
import ru.dndshare.client.maps.*

/** Use the frame and camera from the first press. A change of document,
 * pointer count, mode or focus cancels the tentative decal movement. */
internal fun Modifier.dragDecals(
    tool:DecalTool,decals:List<Decal>,view:MapCamera,scene:Scene,rendered:RenderedScene?,
    cameras:CameraControls?,document:JsonObject,enabled:Boolean,
):Modifier=composed {
    val camera by rememberUpdatedState(view)
    val pixels by rememberUpdatedState(rendered)
    val snapshot by rememberUpdatedState(scene)
    val controls by rememberUpdatedState(cameras)
    pointerInput(tool,tool.cancelDrag,document,decals,enabled) {
        if (enabled && decals.isNotEmpty()) awaitEachGesture {
            val down=awaitFirstDown(requireUnconsumed=false)
            val keys=currentEvent.keyboardModifiers
            if (keys.isCtrlPressed || keys.isMetaPressed || tool.placing || controls?.ready!=true) return@awaitEachGesture
            val frame=pixels ?: return@awaitEachGesture
            val shot=camera
            val surface=snapshot
            val x=(down.position.x*frame.frame.width/shot.viewWidth).toInt()
            val y=(down.position.y*frame.frame.height/shot.viewHeight).toInt()
            val row=decals.getOrNull(frame.frame.decalAt(x,y) ?: return@awaitEachGesture) ?: return@awaitEachGesture
            val original=frame.surface(down.position,shot,surface) ?: return@awaitEachGesture
            val pressed=awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
            if (camera!=shot || controls?.ready!=true || tool.placing) return@awaitEachGesture
            pressed.consume()
            tool.drag=row
            var accepted:Decal?=null
            try {
                while (true) {
                    val event=awaitPointerEvent(PointerEventPass.Initial)
                    val pointer=event.changes.singleOrNull() ?: break
                    if (pointer.id!=pressed.id || pointer.isConsumed || camera!=shot) break
                    pointer.consume()
                    val hit=frame.surface(pointer.position,shot,surface)
                    val next=hit?.let { row.dragTo(original,it) }
                    tool.drag=next ?: row
                    if (!pointer.pressed) {
                        if (event.type==PointerEventType.Release && next!=null &&
                            (pointer.position-down.position).getDistance()>2.dp.toPx()) accepted=next
                        break
                    }
                }
            } finally { tool.drag=null }
            accepted?.let { moved ->
                val api=controls
                if (api!=null && api.ready) {
                    val patch=runCatching { document.saveDecal(moved,true) }.getOrNull()
                    if (patch!=null) api.write(patch)
                }
            }
        }
    }
}
