package ru.dndshare.preview.tools

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.decodeToImageBitmap
import ru.dndshare.client.model.text
import ru.dndshare.data.Administration
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*
import kotlin.math.*

/** Private attachments live only in the open card. Never use the handbook or portrait cache. */
@Composable
internal fun ReportAttachment(service: Administration,id: Long,viewport: Boolean) {
    val media=LocalMedia.current
    val label=if (viewport) "Видимая область экрана" else "Выбранный фрагмент"
    val request=rememberRequest(service,id,viewport,retainOnFailure=false) {
        val raw=media.image(service.image(id,viewport))
        require(raw.size in 1..2*1024*1024)
        raw.decodeToImageBitmap()
    }
    var opened by remember(service,id,viewport) { mutableStateOf(false) }
    ShareHint(label)
    if (request.loading) {
        Box(Modifier.fillMaxWidth().height(104.dp),contentAlignment=Alignment.Center) {
            ShareSpinner(Modifier.size(24.dp))
        }
        return
    }
    Loaded(request) { image ->
        Image(image,label,Modifier.fillMaxWidth().heightIn(max=232.dp)
            .clickable(onClickLabel="Увеличить снимок") { opened=true },contentScale=ContentScale.Fit)
        if (opened) AttachmentViewer(image,label) { opened=false }
    }
}

@Composable
private fun AttachmentViewer(image: ImageBitmap,label: String,close: () -> Unit) {
    var zoom by remember(image) { mutableFloatStateOf(1f) }
    var offset by remember(image) { mutableStateOf(Offset.Zero) }
    ShareDialog(onDismissRequest=close,title={ ShareHeading(label) },confirmButton={
        ShareTextButton(close) { Text("Закрыть") }
    },text={
        Column {
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f,fill=false).heightIn(max=520.dp)
                .clipToBounds().background(Color.Black),contentAlignment=Alignment.Center) {
                val width=constraints.maxWidth.toFloat()
                val height=constraints.maxHeight.toFloat()
                val fit=min(width/image.width,height/image.height)
                fun bounded(v:Offset,z:Float):Offset {
                    val dx=max(0f,(image.width*fit*z-width)/2)
                    val dy=max(0f,(image.height*fit*z-height)/2)
                    return Offset(v.x.coerceIn(-dx,dx),v.y.coerceIn(-dy,dy))
                }
                Image(image,label,Modifier.fillMaxSize().pointerInput(image,width,height) {
                    detectTransformGestures { center,pan,factor,_ ->
                        val next=(zoom*factor).coerceIn(1f,6f)
                        val pivot=center-Offset(width/2,height/2)
                        offset=bounded(pivot+(offset-pivot)*(next/zoom)+pan,next)
                        zoom=next
                    }
                }.graphicsLayer {
                    val shift=bounded(offset,zoom)
                    scaleX=zoom;scaleY=zoom;translationX=shift.x;translationY=shift.y
                },contentScale=ContentScale.Fit)
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                ShareTextButton({ zoom=max(1f,zoom/1.5f);offset=Offset.Zero },enabled=zoom>1f) { Text("−") }
                ShareTextButton({ zoom=1f;offset=Offset.Zero }) { Text("${(zoom*100).roundToInt()}%") }
                ShareTextButton({ zoom=min(6f,zoom*1.5f) },enabled=zoom<6f) { Text("+") }
            }
        }
    })
}

@Composable
internal fun ReportDiagnostics(element:JsonObject) {
    val details=remember(element) {
        buildList {
            fun entry(label:String,value:String) { if (value.isNotBlank()) add("$label · $value") }
            entry("Интерфейс",element.text("renderer"))
            val size=element["viewport"] as? JsonObject
            if (size!=null) entry("Окно",size.text("width")+" × "+size.text("height"))
            val point=element["point"] as? JsonObject
            if (point!=null) entry("Касание",point.text("x")+", "+point.text("y"))
            entry("Элемент",element.text("tagName"))
            entry("Роль",element.text("role"))
            entry("Подпись",element.text("ariaLabel"))
            entry("Текст",element.text("text").take(500))
        }
    }
    if (details.isEmpty()) return
    var open by remember(element) { mutableStateOf(false) }
    ShareTextButton({ open=!open }) { Text(if (open) "Свернуть диагностику" else "Диагностика") }
    if (open) SelectionContainer { Column { details.forEach { ShareHint(it) } } }
}
