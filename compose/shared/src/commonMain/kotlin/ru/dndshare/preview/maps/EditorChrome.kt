package ru.dndshare.preview.maps

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.maps.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun EditorBack() {
    val nav=LocalNav.current
    ShareTextButton({ if (nav.history().dropLast(1).lastOrNull()=="/") {
        nav.restore("/");nav.go("/maps")
    } else nav.back() }) {
        Icon(painterResource(Res.drawable.lucide_arrow_left),null,Modifier.size(16.dp),tint=Share.colors.muted)
        Spacer(Modifier.width(6.dp))
        Text("Карты",color=Share.colors.text,fontSize=13.sp)
    }
}

@Composable
internal fun EditorHeader(
    title:String,status:String?,unlocked:Boolean,rename:(String)->Unit,
    canSave:Boolean,retry:Boolean,saving:Boolean,save:()->Unit,
    openReference:()->Unit,details:(()->Unit)?,
) {
    var editing by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().background(Share.colors.header).heightIn(min=64.dp).padding(horizontal=10.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        EditorBack()
        Column(Modifier.weight(1f).clickable(enabled=unlocked,onClickLabel="Изменить название карты") {
            editing=true
        }.padding(vertical=8.dp)) {
            Text(title.ifBlank { "Без названия" },fontSize=16.sp,lineHeight=19.sp,fontWeight=FontWeight.Bold,
                maxLines=1,overflow=TextOverflow.Ellipsis)
            if (status!=null) Text(status,color=Share.colors.muted,fontSize=11.sp,lineHeight=14.sp,maxLines=2,
                overflow=TextOverflow.Ellipsis)
        }
        if (saving) ShareSpinner(Modifier.size(24.dp))
        else if (status!=null || canSave || retry) ShareIconButton(save,enabled=canSave) {
            Icon(painterResource(if (retry) Res.drawable.lucide_refresh_cw else Res.drawable.lucide_save),
                if (retry) "Повторить отправку" else "Сохранить карту",Modifier.size(20.dp),tint=Share.colors.highlight)
        }
        if (details!=null) ShareIconButton(details) {
            Icon(painterResource(Res.drawable.lucide_ellipsis),"Действия с черновиком",Modifier.size(20.dp))
        }
        ShareIconButton(openReference,Modifier.background(Share.colors.raised,RoundedCornerShape(8.dp))) {
            Icon(painterResource(Res.drawable.lucide_book_open),"Справочник моделей",Modifier.size(22.dp))
        }
    }
    HorizontalDivider(color=Share.colors.border)
    if (editing) {
        var next by remember { mutableStateOf(title) }
        ShareDialog(onDismissRequest={ editing=false },title={ ShareHeading("Название карты") },text={
            ShareField(next,{ next=it.take(160) },Modifier.fillMaxWidth(),singleLine=true,label={ Text("Название") })
        },confirmButton={ ShareButton({
            if (next.trim()!=title) rename(next.trim())
            editing=false
        },enabled=unlocked && next.isNotBlank()) { Text("Готово") } },
            dismissButton={ ShareTextButton({ editing=false }) { Text("Отмена") } })
    }
}

@Composable
internal fun EditorChoices(
    document:JsonObject,unlocked:Boolean,edit:((MapDraft)->MapDraft)->Unit,openTags:()->Unit,close:()->Unit,
) {
    val grid=document["grid"].objectValue()["visible"]!=JsonPrimitive(false)
    ShareDialog(onDismissRequest=close,title={ ShareHeading("Настройки карты") },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            ShareHint("Размер · "+document.text("width")+" × "+document.text("height"))
            if (unlocked) {
                Option("Показывать сетку",grid) { edit { map -> map.grid(!grid) } }
                ShareSecondaryButton(openTags) { Text("Теги карты") }
            }
            Text("Управление",fontWeight=FontWeight.Bold)
            ShareHint("Коснитесь модели для выбора. Чтобы поставить новую, выберите её в панели и коснитесь клетки.")
            ShareHint("Удерживайте элемент для переноса вместе с зависимыми плитками. Движение без удержания сдвигает карту. Shift или правая кнопка мыши вращают обзор. Два пальца меняют масштаб и поворот.")
            ShareHint("Стрелки двигают карту, R поворачивает заготовку, T отражает плитку. Escape отменяет размещение.")
        }
    },confirmButton={ ShareTextButton(close) { Text("Закрыть") } })
}

@Composable
internal fun EditorHistoryMenu(
    message:String,canReset:Boolean,failed:Boolean,repeatWrite:()->Unit,reset:()->Unit,close:()->Unit,
) {
    ShareDialog(onDismissRequest=close,title={ ShareHeading("Черновик карты") },text={
        Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(message)
            if (failed) ShareButton(repeatWrite) { Text("Повторить запись на устройство") }
            else if (canReset) ShareTextButton(reset) { Text("Сбросить черновик",color=Share.colors.danger) }
        }
    },confirmButton={ ShareTextButton(close) { Text("Закрыть") } })
}
