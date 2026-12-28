package ru.dndshare.preview.maps

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.input.key.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.maps.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal class EditorCanvasState {
    val drag=ShelfDrag()
    val selection=SelectionState()
    var leave by mutableStateOf<(() -> Unit)?>(null)
    var history by mutableStateOf(MapHistory())
    var pointerDown by mutableStateOf(false)
    var sceneDialog by mutableStateOf(false)
    var toolDialog by mutableStateOf(false)
    var renaming by mutableStateOf(false)
    val interacting get()=selection.modal || leave!=null || pointerDown || sceneDialog || toolDialog || renaming || drag.model!=null || command!=null
    var toolbarHeight by mutableIntStateOf(0)
    var command by mutableStateOf<String?>(null)
}

internal class EditorActions(
    val state:EditorCanvasState,val undo:(()->Unit)?,val redo:(()->Unit)?,
    val rotate:(()->Unit)?,val flip:(()->Unit)?,val cancel:(()->Unit)?,
    val unlocked:Boolean,val destination:(GridCell)->Unit,
    val move:(ModelMove,GridCell)->Unit,
) {
    fun handle(key:KeyEvent):Boolean {
        val shortcut=key.isCtrlPressed || key.isMetaPressed
        val group=state.selection
        if (unlocked && group.active && group.chosen.size>0 && !group.modal) {
            if (shortcut && key.key==Key.C) { group.operation="copy";return true }
            if (!shortcut && key.key==Key.Delete) { group.dialog="delete";return true }
        }
        val action=when {
            shortcut && key.key==Key.Z -> if(key.isShiftPressed) redo else undo
            shortcut && key.key==Key.Y -> redo
            shortcut || key.isAltPressed -> null
            key.key==Key.R -> rotate
            key.key==Key.T -> flip
            key.key==Key.Escape -> cancel
            else -> null
        }
        action?.invoke()
        return action!=null
    }
}

@Composable
private fun Control(icon:DrawableResource,label:String,action:(()->Unit)?,selected:Boolean=false) {
    val tint=if (selected) Color.White else Share.colors.text
    ShareIconButton({ action?.invoke() },enabled=action!=null,
        modifier=Modifier.size(46.dp).background(if(selected) Share.colors.accent else Share.colors.raised,RoundedCornerShape(8.dp))) {
        Icon(painterResource(icon),label,Modifier.size(17.dp),tint=if (action==null) tint.copy(alpha=.35f) else tint)
    }
}

@Composable
internal fun BoxScope.EditorViewControls(
    actions:EditorActions,threeD:Boolean,orbit:Boolean,toggle:()->Unit,turn:()->Unit,
    zoom:(Float)->Unit,fit:()->Unit,short:Boolean,
) {
    BoxWithConstraints(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp)) {
        val stacked=maxWidth<374.dp
        val showHint=!short && !orbit && maxWidth>=280.dp
        val panel=Modifier.background(Share.colors.surface,RoundedCornerShape(10.dp)).padding(4.dp)
        Column(Modifier.align(Alignment.BottomStart).padding(bottom=if (stacked) 62.dp else 0.dp),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
            if (showHint) {
                Text("Касание — выбрать клетку\nУдержание — перенос модели\nДвумя пальцами — масштаб",
                    Modifier.background(Share.colors.header.copy(alpha=.86f),RoundedCornerShape(12.dp)).padding(10.dp),
                    color=Share.colors.muted,fontSize=11.sp,lineHeight=16.sp)
            }
            Row(panel,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                Control(Res.drawable.lucide_undo_2,"Отменить",actions.undo)
                Control(Res.drawable.lucide_redo_2,"Повторить",actions.redo)
                if (threeD) Control(Res.drawable.lucide_rotate_3d,
                    if (orbit) "Перейти к сдвигу" else "Вращать камеру",turn,orbit)
            }
        }
        Row(Modifier.align(Alignment.BottomEnd).then(panel),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            Control(Res.drawable.lucide_minus,"Уменьшить",{ zoom(.8f) })
            Control(Res.drawable.lucide_scan,"Показать всю карту",fit)
            Control(Res.drawable.lucide_plus,"Увеличить",{ zoom(1.25f) })
            Control(Res.drawable.lucide_box,if (threeD) "Вид сверху" else "Изометрический вид",toggle,!threeD)
        }
    }
}

@Composable
internal fun MapWorkload(scene:Scene,meshes:Map<String,Mesh>,frame:RenderedScene?,elapsedMs:Long,quality:ru.dndshare.data.MapQuality,close:()->Unit) {
    val forced by quality.forced.collectAsState()
    val action=ru.dndshare.preview.rememberAction()
    ShareDialog(onDismissRequest=close,title={ ShareHeading("Нагрузка") },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            fun number(value:Int)=value.toString().reversed().chunked(3).joinToString(" ").reversed()
            @Composable fun field(label:String,value:String) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Text(label,Modifier.weight(1f))
                    Text(value)
                }
            }
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Text("Всегда использовать лёгкие модели",Modifier.weight(1f))
                ShareSwitch(forced==true,{ value -> action.run { quality.set(value) } },enabled=forced!=null && !action.busy)
            }
            ShareHint("В автоматическом режиме при приближении загружаются более детальные модели.")
            ru.dndshare.preview.Feedback(action)
            field("Плитки",number(scene.pieces.count { it.key=="tiles" }))
            field("Объекты",number(scene.pieces.count { it.key=="objects" }))
            field("Источники света",number(scene.lamps.size))
            if (frame==null) ShareHint("Данные кадра доступны в изометрическом виде.")
            else {
                HorizontalDivider(color=Share.colors.border)
                field("Модели",number(meshes.size))
                field("Треугольники моделей",number(scene.pieces.sumOf { it.mesh?.size ?: 0 }))
                field("Пиксели текстур",number(meshes.values.sumOf { it.pixels }))
                field("Разрешение",frame.frame.width.toString()+" × "+frame.frame.height)
                field("Последний кадр",if (elapsedMs==0L) "< 1 мс" else elapsedMs.toString()+" мс")
                ShareHint("Время построения одного кадра на процессоре. Без загрузки моделей и вывода на экран.")
                if (scene.approximate || frame.frame.simplifiedTransparency)
                    ShareHint("Часть сцены показана упрощённо.")
            }
        }
    },confirmButton={ ShareTextButton(close) { Text("Закрыть") } })
}
