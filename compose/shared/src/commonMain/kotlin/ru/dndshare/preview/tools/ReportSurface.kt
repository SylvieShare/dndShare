package ru.dndshare.preview.tools

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*
import kotlin.math.*

private data class Target(val point: IntOffset, val size: IntSize)
private data class Capture(val image: ImageBitmap,val png: ByteArray)

private fun capture(frame: ImageBitmap,target: Target,ratio: Float,codec: PhotoPicker): Capture? {
    val width = (frame.width * ratio).roundToInt().coerceIn(1,frame.width)
    val height = if (ratio >= .999f) frame.height else min(frame.height, max(1, width*3/4))
    val x = target.point.x * frame.width.toFloat() / target.size.width
    val y = target.point.y * frame.height.toFloat() / target.size.height
    val left = (x - width / 2f).roundToInt().coerceIn(0,frame.width-width)
    val top = (y - height / 2f).roundToInt().coerceIn(0,frame.height-height)
    for (limit in listOf(1280,900,640)) {
        val scale = min(1f,limit.toFloat()/max(width,height))
        val out = IntSize(max(1,(width*scale).roundToInt()),max(1,(height*scale).roundToInt()))
        val image = ImageBitmap(out.width,out.height)
        val canvas = Canvas(image)
        canvas.drawImageRect(frame,IntOffset(left,top),IntSize(width,height),IntOffset.Zero,out,
            Paint().apply { filterQuality = FilterQuality.High })
        val center = androidx.compose.ui.geometry.Offset((x-left)*scale,(y-top)*scale)
        for ((color,w) in listOf(Color.Black to 5f,Color(0xffffc477) to 3f)) {
            canvas.drawCircle(center,min(out.width,out.height)*.06f,Paint().apply {
                this.color = color; style = PaintingStyle.Stroke; strokeWidth = w
            })
        }
        val bytes = codec.encode(image)
        if (bytes.size <= 2*1024*1024-2) return Capture(image,bytes)
    }
    return null
}

@Composable
internal fun ReportSurface(platform: String,content: @Composable () -> Unit) {
    val nav = LocalNav.current
    val space = LocalSpace.current
    val issue = nav.report
    val path = nav.current
    val layer = rememberGraphicsLayer()
    val focus = remember { FocusRequester() }
    val window = LocalWindowInfo.current
    var size by remember { mutableStateOf(IntSize.Zero) }
    var sent by remember(space) { mutableStateOf<Long?>(null) }
    fun begin() {
        if (!nav.auth && !nav.report && !nav.picker && !nav.search && !nav.settings && sent == null) nav.report = true
    }
    LaunchedEffect(space, path) { nav.report = false }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Box(Modifier.fillMaxSize().onSizeChanged { size = it }
        .onPreviewKeyEvent {
            when {
                it.type != KeyEventType.KeyDown -> false
                it.key == Key.E && it.isAltPressed && it.isShiftPressed -> { begin(); true }
                it.key == Key.Escape && nav.report -> { nav.report = false; true }
                else -> false
            }
        }.focusRequester(focus).focusable()
        .pointerInput(window.isWindowFocused, path, space) {
            if (window.isWindowFocused) awaitEachGesture {
                var ready = false
                var invalid = false
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val touches = event.changes.filter { it.pressed && it.type == PointerType.Touch }
                    if (touches.size > 4) invalid = true
                    if (touches.size == 4) ready = true
                    if (ready) event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
                if (ready && !invalid && window.isWindowFocused) begin()
            }
        }) {
        val review = reviewInbox(space.administration,path)
        val opened=remember(review,path) { mutableStateOf(false) }
        val inWorkspace=path.startsWith("/char/") || path.startsWith("/sessions/")
        val openReview:(()->Unit)?=if (inWorkspace && !review?.value.isNullOrEmpty()) {
            { opened.value=true }
        } else null
        Box(Modifier.fillMaxSize().drawWithContent {
            if (issue) {
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
            } else drawContent()
        }) { CompositionLocalProvider(LocalReviewCount provides review?.value?.size,LocalOpenReview provides openReview) { content() } }
        if (!issue && !nav.auth && !nav.picker && !nav.search && !nav.settings && sent==null && review!=null)
            ReviewPanel(review,Modifier.align(Alignment.BottomStart).safeDrawingPadding(),opened,floating=!inWorkspace)
        if (issue) {
            var target by remember { mutableStateOf<Target?>(null) }
            val hit = target
            if (hit == null) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha=.20f)).pointerInput(size) {
                    detectTapGestures { point ->
                        if (size.width > 0 && size.height > 0) target = Target(
                            IntOffset(point.x.toInt().coerceIn(0,size.width-1),point.y.toInt().coerceIn(0,size.height-1)),size)
                    }
                }) {
                    Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Share.colors.popup)
                        .padding(12.dp).safeDrawingPadding(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Коснитесь места ошибки",Modifier.weight(1f))
                        ShareTextButton({ nav.report = false }) { Text("Отмена") }
                    }
                }
            } else {
                val frame = rememberRequest(hit) {
                    withContext(Dispatchers.Main) { layer.toImageBitmap() }
                }
                IssueDialog(platform, path, hit, frame, close = { nav.report = false }, sent = {
                    nav.report = false; sent = it
                })
            }
        }
        sent?.let { id ->
            ShareDialog(onDismissRequest = { sent = null },title = { ShareHeading("Заявка №$id отправлена") },
                text = { Text("Спасибо за сообщение об ошибке.") },
                confirmButton = { ShareButton({ sent = null }) { Text("Готово") } })
        }
    }
}

@Composable
private fun IssueDialog(
    client: String,path: String,target: Target,frame: Request<ImageBitmap>,close: () -> Unit,sent: (Long) -> Unit,
) {
    val service = LocalSpace.current.reporter
    val encoder = LocalPhotos.current
    val action = rememberAction()
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var ratio by remember { mutableFloatStateOf(.70f) }
    var attach by remember { mutableStateOf(true) }
    val window = when (LocalWindow.current) {
        ShareWindow.Phone -> "mobile"
        ShareWindow.Tablet -> "tablet"
        ShareWindow.Desktop -> "desktop"
    }
    val bitmap = frame.value
    val crop = rememberRequest(target,bitmap,ratio) {
        if (bitmap == null || encoder == null) null else capture(bitmap,target,ratio,encoder)
    }
    val waiting = attach && (frame.loading || crop.loading)
    ShareDialog(onDismissRequest = { if (!action.busy) close() },title = { ShareHeading("Сообщить об ошибке") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (waiting) ShareHint("Готовим снимок…")
                val preview = crop.value
                if (preview != null) {
                    if (attach) Image(preview.image,"Отправляемый фрагмент",Modifier.fillMaxWidth().heightIn(max=206.dp))
                    FlowRow {
                        if (attach) {
                            ShareTextButton({ ratio = (ratio-.15f).coerceAtLeast(.25f) },enabled = ratio > .25f) { Text("Меньше") }
                            ShareTextButton({ ratio = (ratio+.15f).coerceAtMost(1f) },enabled = ratio < 1f) { Text("Больше") }
                        }
                        ShareTextButton({ attach = !attach }) { Text(if (attach) "Убрать снимок" else "Приложить снимок") }
                    }
                    if (attach) ShareHint("Проверьте, что на снимке нет личных данных.")
                } else if (!waiting) ShareHint("Снимок недоступен. Можно отправить описание.")
                ShareLabeledField(title,{ title = it.take(160) },"Заголовок")
                ShareField(description,{ description = it.take(4000) },Modifier.fillMaxWidth(),
                    label = { Text("Что произошло?") },minLines = 3,maxLines = 8)
                Feedback(action)
            }
        },confirmButton = { ShareButton({
            val report = UiIssue(path,window,client,target.point.x,target.point.y,target.size.width,target.size.height,
                title,description,if (attach) crop.value?.png else null)
            action.run { sent(service.submit(report)) }
        },enabled = !waiting && description.isNotBlank(),busy = action.busy) { Text("Отправить") } },
        dismissButton = { ShareTextButton(close,enabled = !action.busy) { Text("Отмена") } })
}
