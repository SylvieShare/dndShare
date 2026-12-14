package ru.dndshare.preview.maps

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import kotlin.math.*
import org.jetbrains.compose.resources.decodeToImageBitmap
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.*
import ru.dndshare.client.character.SheetPatch
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun DecalPicker(tool:DecalTool,rows:List<Decal>,ready:Boolean) {
    val space=LocalSpace.current
    val media=LocalMedia.current
    val personal=rememberRequest(space) { space.maps.personalDecals() }
    var upload by remember { mutableStateOf(false) }
    val picker=LocalPhotos.current
    var limit by remember { mutableIntStateOf(8) }
    val groups=mapOf("traces" to "Следы","graffiti" to "Граффити","posters" to "Плакаты","custom" to "Свои")
    ShareDialog(onDismissRequest={ tool.palette=false },title={ ShareHeading("Декали") },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
            ShareHint("Выберите рисунок, затем коснитесь поверхности 3D-модели. На карте можно нажать на сам рисунок.")
            if (picker!=null) ShareSecondaryButton({ upload=true }) { Text("Загрузить свою") }
            if (rows.size>=512) ShareHint("На карте уже 512 декалей.")
            for ((type,label) in groups) {
                val choices=if (type=="custom") personal.value.orEmpty() else builtinDecals.filter { it.category==type }
                SectionHeading(label,choices.size)
                if (type=="custom") {
                    if (personal.loading) ShareSkeleton(Modifier.height(52.dp))
                    if (personal.failure!=null) ShareTextButton(personal::retry) { Text("Повторить загрузку") }
                }
                for (pair in choices.take(limit).chunked(2)) Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    for (image in pair) ShareTile(Modifier.weight(1f),padding=PaddingValues(7.dp),
                        enabled=ready && rows.size<512,onClick={
                            tool.cancel()
                            tool.selected=image
                            tool.palette=false
                        }) {
                        val art=rememberRequest(media,image.url) {
                            decalBytes(image.url,media).decodeToImageBitmap()
                        }
                        Box(Modifier.fillMaxWidth().height(64.dp).background(Share.colors.raised,MaterialTheme.shapes.small),
                            contentAlignment=Alignment.Center) {
                            art.value?.let { Image(it,image.name,Modifier.fillMaxSize(),contentScale=ContentScale.Fit) }
                            if (art.loading) ShareSkeleton(Modifier.fillMaxSize())
                        }
                        Text(image.name,maxLines=2,overflow=TextOverflow.Ellipsis)
                    }
                    if (pair.size==1) Spacer(Modifier.weight(1f))
                }
                if (choices.size>limit) ShareTextButton({ limit+=8 }) { Text("Показать ещё") }
            }
        }
    },confirmButton={ ShareTextButton({ tool.palette=false }) { Text("Закрыть") } })
    if (upload && picker!=null) UploadDecal(picker,{ upload=false }) {
        upload=false
        personal.retry()
    }
}

@Composable
private fun UploadDecal(picker:PhotoPicker,close:()->Unit,saved:()->Unit) {
    val space=LocalSpace.current
    val action=rememberAction()
    var name by remember { mutableStateOf("") }
    var png by remember { mutableStateOf<ByteArray?>(null) }
    var bitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    ShareDialog(onDismissRequest={ if (!action.busy) close() },title={ ShareHeading("Своя декаль") },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding(),
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            ShareLabeledField(name,{ name=it.take(100).filterNot(Char::isISOControl) },"Название")
            bitmap?.let { Image(it,name,Modifier.fillMaxWidth().height(160.dp),contentScale=ContentScale.Fit) }
            ShareSecondaryButton({ action.run {
                val raw=picker.pick(8*1024*1024) ?: return@run
                if (raw.size>8*1024*1024) throw Problem(413,"После обработки файл превышает 8 МБ.")
                val image=withContext(Dispatchers.Default) { raw.decodeToImageBitmap() }
                if (max(image.width,image.height)>2048) throw Problem(400,"Уменьшите изображение до 2048 пикселей.")
                png=raw
                bitmap=image
            } },enabled=!action.busy) { Text(if(png==null) "Выбрать изображение" else "Заменить изображение") }
            ShareHint("До 2048 × 2048 пикселей и 8 МБ. Рисунок будет доступен в библиотеке аккаунта.")
            Feedback(action)
        }
    },confirmButton={ ShareButton({ action.run {
        space.photos.decal(requireNotNull(png),name)
        saved()
    } },enabled=png!=null && name.isNotBlank(),busy=action.busy) { Text("Загрузить") } },
        dismissButton={ ShareTextButton(close,enabled=!action.busy) { Text("Отмена") } })
}

@Composable
internal fun DecalSettings(tool:DecalTool,original:Decal,doc:JsonObject,ready:Boolean,write:(SheetPatch)->Unit) {
    var draft by remember(original) { mutableStateOf(original) }
    var removing by remember(original) { mutableStateOf(false) }
    val unchanged=doc.rows("decals").firstOrNull { it.text("id")==original.id }?.let(Decal::read)==original
    val canWrite=ready && unchanged
    fun close() { tool.editing=null }
    fun rounded(value:Float)=(value*100).roundToInt()/100f
    ShareDialog(onDismissRequest=::close,title={ ShareHeading(if(removing)"Удалить декаль?" else "Декаль") },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding(),
            verticalArrangement=Arrangement.spacedBy(6.dp)) {
            if (!unchanged) ShareHint("Декаль изменилась. Выберите её заново.")
            else if (removing) Text("«"+original.name+"» будет удалена только с этой карты.")
            else {
                ShareLabeledField(draft.name,{ draft=draft.copy(name=it.take(100)) },"Название")
                ShareHint("Ширина · "+rounded(draft.width))
                Slider(draft.width,{ draft=draft.copy(width=rounded(it)) },valueRange=.02f..16f)
                ShareHint("Высота · "+rounded(draft.height))
                Slider(draft.height,{ draft=draft.copy(height=rounded(it)) },valueRange=.02f..16f)
                ShareHint("Поворот · "+draft.rotation.roundToInt()+"°")
                Slider(draft.rotation,{ draft=draft.copy(rotation=round(it)) },valueRange=-360f..360f)
                ShareHint("Непрозрачность · "+(draft.opacity*100).roundToInt()+"%")
                Slider(draft.opacity,{ draft=draft.copy(opacity=rounded(it)) })
                ShareHint("Глубина · "+rounded(draft.depth))
                Slider(draft.depth,{ draft=draft.copy(depth=rounded(it)) },valueRange=.01f..2f)
                Tint(draft.color) { draft=draft.copy(color=it) }
                if (draft.color!="#ffffff") ShareTextButton({ draft=draft.copy(color="#ffffff") }) { Text("Исходный оттенок") }
                ShareTextButton({ tool.moving=draft;close() },enabled=canWrite) { Text("Переместить на поверхность") }
                ShareTextButton({ tool.copying=draft;close() },
                    enabled=canWrite && doc.rows("decals").size<512) { Text("Копировать") }
                ShareTextButton({ removing=true },enabled=canWrite) { Text("Удалить",color=Share.colors.danger) }
            }
        }
    },confirmButton={ ShareButton({
        write(if (removing) doc.deleteDecal(original.id) else doc.saveDecal(draft.copy(name=draft.name.trim()),true))
        close()
    },enabled=canWrite && (removing || draft!=original && draft.name.isNotBlank()),destructive=removing) {
        Text(if(removing)"Удалить" else "Сохранить")
    } },dismissButton={ ShareTextButton({ if(removing)removing=false else close() }) { Text("Отмена") } })
}
