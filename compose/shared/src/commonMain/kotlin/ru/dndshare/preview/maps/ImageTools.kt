package ru.dndshare.preview.maps

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.decodeToImageBitmap
import ru.dndshare.client.character.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

private class Background(val png: ByteArray, val bitmap: ImageBitmap)

@Composable
internal fun CreateImageMap(book: CampaignBook,close: () -> Unit,open: (String) -> Unit) {
    val picker = LocalPhotos.current ?: return
    val space = LocalSpace.current
    val action = rememberAction()
    var name by remember { mutableStateOf("") }
    var cells by remember { mutableIntStateOf(24) }
    var selected by remember { mutableStateOf<Background?>(null) }
    val file = selected
    var imageId by remember(file) { mutableStateOf<Long?>(null) }
    val height = file?.let { runCatching { BattleImage.height(cells,it.bitmap.width,it.bitmap.height) } }
    ShareDialog(onDismissRequest={ if (!action.busy) close() },title={ ShareHeading("Карта на изображении") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding(),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ShareLabeledField(name,{ name=it.take(160) },"Название",enabled=!action.busy)
                if (file != null) Image(file.bitmap,"Эскиз карты",Modifier.fillMaxWidth().height(170.dp),contentScale=ContentScale.Fit)
                ShareSecondaryButton({
                    action.run {
                        val bytes = picker.pick(30 * 1024 * 1024) ?: return@run
                        if (bytes.size>8 * 1024 * 1024) throw ru.dndshare.data.Problem(413,"После обработки файл превышает 8 МБ.")
                        val bitmap = withContext(Dispatchers.Default) { bytes.decodeToImageBitmap() }
                        selected = Background(bytes,bitmap)
                    }
                },enabled=!action.busy && imageId==null) { Text(if (file==null) "Выбрать изображение" else "Заменить изображение") }
                Counter("Ширина в клетках",cells,2..160) { if (!action.busy) cells=it }
                if (height?.isSuccess==true) ShareHint("Размер карты · $cells × " + height.getOrThrow())
                if (height?.isFailure==true) ShareHint(height.exceptionOrNull()?.message.orEmpty())
                ShareHint("При создании изображение сохранится в вашем хранилище. Сетку можно настроить позже.")
                Feedback(action)
            }
        },
        confirmButton={ ShareButton({
            if (file!=null) action.run {
                val id = imageId ?: space.photos.map(file.png).also { imageId=it }
                val next = book.service.createImage(book.view,name,id,cells)
                close()
                book.request.retry()
                open(next)
            }
        },enabled=name.isNotBlank() && height?.isSuccess==true && book.ready,busy=action.busy) { Text("Создать") } },
        dismissButton={ ShareTextButton(close,enabled=!action.busy) { Text("Отмена") } })
}

@Composable
internal fun CalibrateImage(tactical: TacticalMap, save: (() -> SheetPatch) -> Unit) {
    val data = tactical.document["image"].objectValue()
    var scale by remember(data) { mutableStateOf(data.text("cellPixels")) }
    var x by remember(data) { mutableStateOf(data.text("offsetX").ifBlank { "0" }) }
    var y by remember(data) { mutableStateOf(data.text("offsetY").ifBlank { "0" }) }
    fun number(value: String) = value.trim().replace(',','.').toFloatOrNull() ?: Float.NaN
    val valid = number(scale) in 1f..4096f && number(x) in -160f..160f && number(y) in -160f..160f
    ShareLabeledField(scale,{ scale=it.take(20) },"Пикселей в клетке")
    ShareLabeledField(x,{ x=it.take(20) },"Смещение по X")
    ShareLabeledField(y,{ y=it.take(20) },"Смещение по Y")
    ShareHint("Клетка от 1 до 4096 пикселей. Смещение указывается в клетках от −160 до 160.")
    ShareButton({ save { tactical.alignImage(number(scale),number(x),number(y)) } },enabled=valid) { Text("Применить") }
    val grid = tactical.document["grid"].objectValue()["visible"] == JsonPrimitive(true)
    Option("Показывать сетку", grid) {
        save { SheetPatch(path=sheetPath("document","grid","visible"),value=JsonPrimitive(it)) }
    }
}

internal data class DrawZone(val name: String, val level: String, val origin: GridCell? = null)
