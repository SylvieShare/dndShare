package ru.dndshare.preview.maps

import ru.dndshare.preview.FormDialog
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import kotlin.math.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.*
import ru.sylvieshare.ui.*

private fun MapCamera.point(value:Vertex)=project(value.x,value.z,value.y).screen()

/** Drag an editable camera on a horizontal plane. The target and body use their own elevations. */
@Composable
internal fun CameraHandles(
    document:JsonObject, id:String, projection:MapCamera, controls:CameraControls,
    modify:(SceneView)->Unit, exit:()->Unit, transform:(Offset,Offset,Float,Float)->Unit,
) {
    val row=document.rows("cameras").firstOrNull { it.text("id")==id }
    val start=remember(row) {
        SceneView.read(row?.get("view"))?.let {
            val delta = it.position-it.target
            if (delta.dot(delta)>9000f) it.editorCamera() else it
        }
    }
    if (row==null || start==null) { LaunchedEffect(id,row) { exit() };return }
    var changing by remember(row) { mutableStateOf<SceneView?>(null) }
    var targetMode by remember(id) { mutableStateOf(false) }
    val keyboard = remember(id) { FocusRequester() }
    LaunchedEffect(id) { keyboard.requestFocus() }
    var revision by remember(id) { mutableIntStateOf(0) }
    val next=changing ?: start
    val current by rememberUpdatedState(controls)
    val move by rememberUpdatedState(transform)
    val color=Share.colors.highlight
    val blue=Color(0xff5cd5ed)
    val editable = controls.ready
    val close = (projection.point(start.position)-projection.point(start.target)).getDistance() <
        with(androidx.compose.ui.platform.LocalDensity.current) { 32.dp.toPx() }
    Canvas(Modifier.fillMaxSize().padding(bottom=48.dp).focusRequester(keyboard)
        .onPreviewKeyEvent {
            if (it.key==Key.Escape && it.type==KeyEventType.KeyDown) {
                if (changing==null) exit() else { changing=null;revision++ }
                true
            } else false
        }.focusable().pointerInput(id,start,projection,editable,targetMode,revision,document) {
        if (!editable) return@pointerInput
        awaitEachGesture {
            val down=awaitFirstDown(requireUnconsumed=false)
            val a=(down.position-projection.point(start.position)).getDistance()
            val b=(down.position-projection.point(start.target)).getDistance()
            if (minOf(a,b)>28.dp.toPx()) return@awaitEachGesture
            val aim=if (close) targetMode else b<a
            val level=if (aim) start.target.y else start.position.y
            val origin=projection.onPlane(down.position.x,down.position.y,level) ?: return@awaitEachGesture
            val pressed=awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
            pressed.consume()
            changing=start
            var accepted:SceneView?=null
            try {
                while (true) {
                    val event=awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.size!=1) break
                    val pointer=event.changes.single()
                    if (pointer.id!=pressed.id || pointer.isConsumed) break
                    val location=pointer.position
                    if (location.x !in 0f..size.width.toFloat() || location.y !in 0f..size.height.toFloat()) break
                    val actual=projection.onPlane(location.x,location.y,level) ?: break
                    val delta=actual-origin
                    val pose=if (aim) start.lookingAt(start.target.x+delta.x,start.target.z+delta.z)
                        else start.translated(delta.x,delta.z)
                    pointer.consume()
                    changing=pose
                    if (!pointer.pressed) {
                        if (pose!=null && (location-down.position).getDistance()>2.dp.toPx()) accepted=pose
                        break
                    }
                }
            } finally { changing=null }
            accepted?.let { view ->
                if (current.ready) current.write(document.saveCamera(row.text("name"),view,id))
            }
        }
    }.pointerInput(id) {
        detectTransformGestures { center,pan,zoom,rotation ->
            if (changing==null) move(center,pan,zoom,rotation)
        }
    }) {
        val body=projection.point(next.position)
        val center=projection.point(next.target)
        val corners=next.frame().map { projection.point(it) }
        val stroke=1.5.dp.toPx()
        for ((i,p) in corners.withIndex()) {
            drawLine(blue.copy(alpha=.45f),body,p,stroke)
            drawLine(blue,p,corners[(i+1)%corners.size],stroke)
        }
        drawLine(Color.Black,body,center,4.dp.toPx())
        drawLine(color,body,center,stroke)
        drawCircle(Color.Black,11.dp.toPx(),body)
        drawCircle(if (targetMode && close) blue else color,8.dp.toPx(),body)
        drawCircle(Color.Black,14.dp.toPx(),center,style=Stroke(4.dp.toPx()))
        drawCircle(blue,14.dp.toPx(),center,style=Stroke(stroke))
        drawCircle(blue,3.dp.toPx(),center)
    }
    Column(Modifier.fillMaxWidth().padding(6.dp).background(Share.colors.popup,MaterialTheme.shapes.medium)
        .padding(8.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(row.text("name"),Modifier.weight(1f),maxLines=1)
            ShareTextButton({ modify(next) },enabled=editable && changing==null) { Text("Настроить") }
            ShareTextButton(exit) { Text("Готово") }
        }
        if (close) Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            ShareChip(!targetMode,{ targetMode=false }) { Text("Камера") }
            ShareChip(targetMode,{ targetMode=true }) { Text("Цель") }
        }
        ShareHint(if (!editable) "Сохранение…" else "Удерживайте точку и перемещайте. Камера сдвинет весь кадр, цель изменит направление.")
    }
}

@Composable
internal fun CameraSettings(
    original:SceneView, name:String,scene:Scene,projection:MapCamera,grid:Boolean,
    close:()->Unit,save:(String,SceneView)->Unit,
) {
    var height by remember(original) { mutableFloatStateOf(original.position.y) }
    var width by remember(original) { mutableFloatStateOf(original.width) }
    var label by remember(name) { mutableStateOf(name) }
    val view=remember(original,height,width) { original.adjusted(height,width) }
    fun rounded(value:Float)=round(value*10f)/10f
    FormDialog(onDismissRequest=close,title={ ShareHeading("Настройка камеры") },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding(),
            verticalArrangement=Arrangement.spacedBy(7.dp)) {
            ShareLabeledField(label,{ label=it.take(100) },"Название ракурса")
            if (view==null) ShareHint("Камера и цель не должны совпадать.")
            else {
                val frame=remember(scene,view,grid) {
                    val w=min(440f,260f*view.aspect)
                    val camera=MapCamera(projection.width,projection.height,w,w/view.aspect,1f,0f,0f,0f,90f,view)
                    renderScene(scene,camera,true,grid,null)
                }
                Image(frame.image,"Предпросмотр",Modifier.fillMaxWidth().height(166.dp))
            }
            ShareHint("Высота · "+rounded(height))
            Slider(height,{ height=rounded(it) },valueRange=min(0f,original.position.y)..max(32f,original.position.y))
            ShareHint("Ширина кадра · "+rounded(width)+" клеток")
            Slider(width,{ width=rounded(it).coerceIn(.25f,2000f) },
                valueRange=min(.5f,original.width)..max(300f,original.width))
        }
    },confirmButton={ ShareButton({ view?.let { save(label.trim(),it) } },
        enabled=view!=null && label.isNotBlank() && (label.trim()!=name || view!=original)) { Text("Сохранить") } },
        dismissButton={ ShareTextButton(close) { Text("Отмена") } })
}
