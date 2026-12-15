package ru.dndshare.preview.maps

import ru.dndshare.preview.ActionMenu
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal fun SelectionState.place(
    current:MapDraft,models:Map<String,TileModel>,cell:GridCell,
):MapDraft {
    val result=when(operation) {
        "copy" -> {
            val pasted=ModelCopy(current.document,chosen,models).paste(current,cell)
            chosen=pasted.selection
            pasted.draft
        }
        "move" -> {
            require(chosen.tiles.isNotEmpty() && chosen.objects.isEmpty())
            val group=ModelMove(current.document,models,"tiles",chosen.tiles.first(),chosen)
            group.apply(current,GridCell(cell.x-group.origin.x,cell.y-group.origin.y))
        }
        else -> current
    }
    operation=""
    return result
}

@Composable
internal fun SelectionPanel(
    state:SelectionState,document:JsonObject,models:Map<String,TileModel>,unlocked:Boolean,
    apply:((MapDraft)->MapDraft)->Unit,turn:()->Unit,mirror:()->Unit,clearError:()->Unit,
) {
    val selected=state.chosen
    val hasItems=selected.size>0
    val place=state.operation.isNotEmpty()
    val eligible=hasItems && selected.objects.isEmpty()
    val names=remember(selected,document,models) {
        buildList {
            for (key in listOf("tiles","objects")) for (row in document.rows(key)) {
                if (!selected.includes(key,row.text("id"))) continue
                add(models[row.text("modelId")]?.name ?: props[row.text("kind")] ?: "Модель")
            }
        }.groupingBy { it }.eachCount()
    }
    val title=when {
        state.operation=="move" -> "Перенос группы"
        state.operation=="copy" -> "Копия группы"
        !hasItems -> "Выбор на карте"
        selected.size==1 -> names.keys.firstOrNull() ?: "Модель"
        else -> "Выделено · "+selected.size
    }
    fun close() { state.dialog="" }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(title,Modifier.weight(1f),fontWeight=FontWeight.Bold,fontSize=15.sp)
        if (!place && hasItems) ShareIconButton({ state.dialog="list" }) {
            Icon(painterResource(Res.drawable.lucide_ellipsis),"Состав группы",Modifier.size(18.dp))
        }
        ShareTextButton({ state.cancel();clearError() }) { Text(if(place)"Отмена" else "Готово") }
    }
    if (place) ShareHint("Коснитесь клетки для верхнего левого угла группы.")
    else if (!hasItems) ShareHint("Касайтесь моделей по одной или протяните рамку вокруг плиток. Для добавления рамкой удерживайте Ctrl или Cmd.")
    else Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
        ShareTextButton({ state.dialog="area" },enabled=unlocked) { Text("В область") }
        if (eligible) ShareTextButton({ state.operation="move";clearError() },enabled=unlocked) { Text("Сдвиг") }
        ShareIconButton({ state.operation="copy";clearError() },enabled=unlocked) {
            Icon(painterResource(Res.drawable.lucide_copy),"Скопировать",Modifier.size(19.dp))
        }
        ShareIconButton({ state.dialog="delete" },enabled=unlocked) {
            Icon(painterResource(Res.drawable.lucide_trash),"Удалить выделение",Modifier.size(19.dp),tint=Share.colors.danger)
        }
    }
    if (!place && hasItems) FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        ShareTextButton(turn,enabled=unlocked) {
            Icon(painterResource(Res.drawable.lucide_rotate_3d),null,Modifier.size(16.dp))
            Text(" Поворот 90°")
        }
        if (selected.tiles.isNotEmpty()) ShareTextButton(mirror,enabled=unlocked) { Text("Зеркало") }
    }
    when(state.dialog) {
        "area" -> SelectAreaForGroup(document,unlocked,::close) { area,name ->
            apply { draft -> draft.groupArea(selected,area,name).also { state.reset() } }
        }
        "list" -> ActionMenu(onDismissRequest=::close,title={ ShareHeading(title) },text={
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                for ((name,count) in names) ShareValueRow(name,count.toString())
                ShareHint("Со смещением плиток переносятся опирающиеся на них ярусы, закреплённые предметы и свет.")
                if (!eligible) ShareHint("Для сдвига группы выделите только плитки. Отдельный предмет переносится удержанием.")
            }
        },confirmButton={ ShareTextButton(::close) { Text("Закрыть") } })
        "delete" -> {
            val proposal=remember(document,selected,models) { runCatching { GroupRemoval(document,selected,models) } }
            val change=proposal.getOrNull()
            ShareDialog(onDismissRequest=::close,title={ ShareHeading("Удалить выделение?") },text={
                if (change==null) Text(proposal.exceptionOrNull()?.message ?: "Состав карты изменился.")
                else Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text("Плиток · "+change.group.tiles.size+"    Предметов · "+change.group.objects.size)
                    if (change.extra>0) Text("В это число входят зависимые элементы вне выделения · "+change.extra,
                        color=Share.colors.danger)
                    if (change.lights+change.decals>0) Text("Также будут удалены привязанные источники света · "+
                        change.lights+" и декали · "+change.decals)
                    ShareHint("Выбранные элементы будут исключены из областей. Отмена вернёт всю группу.")
                }
            },confirmButton={
                if (change!=null) ShareButton({
                    close()
                    apply { draft -> change.apply(draft).also { state.reset() } }
                },destructive=true,enabled=unlocked) { Text("Удалить") }
            },dismissButton={ ShareTextButton(::close) { Text("Отмена") } })
        }
    }
}

@Composable
private fun SelectAreaForGroup(
    document:JsonObject,enabled:Boolean,close:()->Unit,confirm:(String?,String?)->Unit,
) {
    val areas=document.rows("areas")
    var selected by remember(document) { mutableStateOf("new") }
    var name by remember(document) { mutableStateOf("Область "+(areas.size+1)) }
    ShareDialog(onDismissRequest=close,title={ ShareHeading("Состав области") },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            ShareHint("При переносе элементы выйдут из прежних областей. Изменение можно отменить целиком.")
            ShareValueRow("Новая область",if (selected=="new") "Выбрано" else "",filled=selected=="new",
                onClick={ selected="new" })
            if (selected=="new") ShareField(name,{name=it.take(100)},Modifier.fillMaxWidth(),
                singleLine=true,label={ Text("Название") })
            for (area in areas) {
                val key="area:"+area.text("id")
                ShareValueRow(area.text("name"),if(selected==key)"Выбрано" else if(area.flag("hidden"))"Скрыта" else "",
                    filled=selected==key,onClick={ selected=key })
            }
            if (areas.isNotEmpty()) ShareValueRow("Исключить из областей",if (selected=="none") "Выбрано" else "",
                filled=selected=="none",onClick={ selected="none" })
        }
    },confirmButton={ ShareButton({
        close()
        confirm(selected.takeIf { it.startsWith("area:") }?.substringAfter(':'),name.takeIf { selected=="new" })
    },enabled=enabled && (selected!="new" || name.isNotBlank() && areas.size<200)) { Text("Применить") } },
        dismissButton={ ShareTextButton(close) { Text("Отмена") } })
}
