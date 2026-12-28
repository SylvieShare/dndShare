package ru.dndshare.preview.maps

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*
import kotlin.math.roundToInt

/** Latest canvas center, sampled only when the master chooses to send it. */
internal class TableCenter {
    private var point:Pair<Float,Float>?=null
    fun set(x:Float,y:Float) {
        if (x.isFinite() && y.isFinite()) point=x.coerceIn(-160f,320f) to y.coerceIn(-160f,320f)
    }
    fun applyTo(camera:TableCamera)=point?.let { camera.copy(fit=false,x=it.first,y=it.second) } ?: camera
}

@Composable
internal fun TableSettings(book:CampaignBook,map:JsonObject,center:TableCenter,close:()->Unit) {
    val sessions=LocalSpace.current.sessions
    val nav=LocalNav.current
    val clipboard=LocalClipboardManager.current
    val path="/map-screen/"+book.view.session.displayCode
    val id=map.text("id")
    val doc=map["document"].objectValue()
    val display=book.request.value?.data?.get("display").objectValue()
    val same=display.text("mapId")==id
    val live=same && display.flag("visible")
    val current=display["camera"].objectValue().takeIf { same } ?: JsonObject(emptyMap())
    val width=doc["width"].number(1)
    val height=doc["height"].number(1)
    val currentCamera=TableCamera.read(current,width,height)
    val initial=if (currentCamera.fit) currentCamera.copy(x=width/2f,y=height/2f) else currentCamera
    var camera by remember(id,display) { mutableStateOf(initial) }
    var pixels by remember(id,display) { mutableStateOf(initial.cellPixels.roundToInt().toString()) }
    var desired by remember { mutableStateOf("25") }
    var measured by remember { mutableStateOf("25") }
    var copied by remember { mutableStateOf(false) }
    fun value(s:String)=s.replace(',','.').toFloatOrNull() ?: Float.NaN
    fun send(visible:Boolean) {
        book.action.run {
            try {
                sessions.showMap(book.view,display,id,visible,table=if (visible) camera else null)
                close()
            } finally { book.request.retry() }
        }
    }
    FormDialog(onDismissRequest={ if (!book.action.busy) close() },scrollable=true,
        title={ ShareHeading("Игровой стол") },text={
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                ShareTitle(map.text("name"))
                ShareHint(if (live) "На экране игроков" else "Карта не транслируется")
                if (current["view"] is JsonObject) ShareHint("Применение настроек заменит ракурс сцены видом сверху.")
                Option("Вписывать всю карту",camera.fit) { camera=camera.copy(fit=it) }
                if (!camera.fit) {
                    ShareLabeledField(pixels,{ pixels=it.take(7);val n=value(pixels)
                        if (n in 8f..400f) camera=camera.copy(cellPixels=n) },"Клетка, пикселей")
                    if (value(pixels) !in 8f..400f) ShareHint("Введите от 8 до 400 пикселей.")
                    ShareHint("Измерьте клетку линейкой на экране игроков.")
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)) { ShareLabeledField(desired,{ desired=it.take(7) },"Нужно, мм") }
                        Box(Modifier.weight(1f)) { ShareLabeledField(measured,{ measured=it.take(7) },"Измерено, мм") }
                    }
                    ShareSecondaryButton({
                        camera=camera.calibrated(value(desired),value(measured))
                        pixels=((camera.cellPixels*100).roundToInt()/100f).toString()
                    },enabled=value(desired) in 10f..100f && value(measured) in 5f..200f && value(pixels) in 8f..400f) {
                        Text("Применить калибровку")
                    }
                }
                ShareSecondaryButton({ camera=center.applyTo(camera) }) { Text("Перенести центр обзора") }
                ShareSecondaryButton({ camera=camera.copy(rotation=(camera.rotation+90)%360) }) {
                    Text("Повернуть стол · "+camera.rotation+"°")
                }
                FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    ShareTextButton({ nav.go(path) }) { Text("Экран карты") }
                    ShareTextButton({ clipboard.setText(AnnotatedString("https://dndshare.ru"+path));copied=true }) {
                        Text(if (copied) "Ссылка скопирована" else "Копировать ссылку")
                    }
                }
                Feedback(book.action)
            }
        },confirmButton={
            ShareButton({ send(true) },enabled=book.ready && (camera.fit || value(pixels) in 8f..400f),busy=book.action.busy) {
                Text(if (live) "Применить" else "Показать")
            }
        },dismissButton={
            if (live) ShareTextButton({ send(false) },enabled=book.ready) { Text("Скрыть") }
            else ShareTextButton(close,enabled=!book.action.busy) { Text("Отмена") }
        })
}
