package ru.dndshare.preview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.Alignment
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.sylvieshare.ui.*
import kotlin.math.*

interface PhotoPicker {
    /** Read locally. DictionaryGlyph validates and rebuilds the vector before any upload. */
    suspend fun pickSvg():String?
    /** Returns a downsampled, oriented image. Null means the user cancelled the picker. */
    suspend fun pick(limit: Int): ByteArray?
    fun encode(image: ImageBitmap): ByteArray
    suspend fun selectGallery(consume:suspend (PhotoInput)->Unit)
    suspend fun saveImage(file:PhotoExport)

    val supportsDrop: Boolean get() = false

    /** Platforms with file drops pass a deferred, size-checked local read to the same crop editor. */
    @Composable
    fun dropTarget(limit: Int, enabled: Boolean, dropped: (suspend () -> ByteArray) -> Unit): Modifier = Modifier
}

internal val LocalPhotos = staticCompositionLocalOf<PhotoPicker?> { null }

internal data class Crop(val zoom: Float = 1f, val cx: Float = .5f, val cy: Float = .5f) {
    fun bounds(width: Int, height: Int, icon: Boolean): IntRect {
        require(width > 0 && height > 0)
        val ratio = if (icon) 1f else .8f
        val h = min(height.toFloat(), width / ratio) / zoom.coerceIn(1f, 6f)
        val w = (h * ratio).roundToInt().coerceIn(1, width)
        val pixels = h.roundToInt().coerceIn(1, height)
        val x = (cx * width - w / 2f).roundToInt().coerceIn(0, width - w)
        val y = (cy * height - pixels / 2f).roundToInt().coerceIn(0, height - pixels)
        return IntRect(x, y, x + w, y + pixels)
    }
}

internal fun renderPortrait(
    source:ImageBitmap,rect:IntRect,icon:Boolean,monochrome:Boolean=false,heightLimit:Int=if (icon) 256 else 1280,
):ImageBitmap {
    val height = min(rect.height,heightLimit)
    val width = if (icon) height else (height * .8f).roundToInt().coerceAtLeast(1)
    val image = ImageBitmap(width, height)
    val canvas = Canvas(image)
    canvas.drawImageRect(source, rect.topLeft, rect.size, IntOffset.Zero, IntSize(width, height),
        Paint().apply {
            filterQuality=FilterQuality.High
            if (monochrome) colorFilter=ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
        })
    return image
}

@Composable
internal fun PortraitField(
    value: JsonObject?, icon: Boolean, enabled: Boolean, fallback: String? = null,
    allowDrop: Boolean = false, cropOpen: ((Boolean) -> Unit)? = null, change: (JsonObject?) -> Unit,
) {
    val photos = LocalSpace.current.photos
    val latest by rememberUpdatedState(change)
    EditablePhoto(value,icon,enabled,rememberAction(),false,fallback,allowDrop,cropOpen) { bytes ->
        val uploaded = bytes?.let { photos.upload(it, icon) }
        latest(uploaded)
    }
}

@Composable
internal fun EditablePhoto(
    value: JsonObject?, icon: Boolean, enabled: Boolean, action: Action,
    immediate: Boolean, fallback: String? = null, allowDrop: Boolean = false,
    cropOpen: ((Boolean) -> Unit)? = null, save: suspend (ByteArray?) -> Unit,
) {
    val picker = LocalPhotos.current ?: return
    val space = LocalSpace.current
    val media = LocalMedia.current
    val nav = LocalNav.current
    var clearing by remember { mutableStateOf(false) }
    var input by remember(space) { mutableStateOf<ImageBitmap?>(null) }
    val title = if (icon) "Иконка" else "Портрет"
    val busy = action.busy || !enabled
    val url = value?.text("url")?.takeIf { it.isNotBlank() }
    val limit = (if (icon) 5 else 8) * 1024 * 1024
    fun choose(current: Boolean, dropped: (suspend () -> ByteArray)? = null) {
        if (space.user == null) { nav.login(); return }
        action.run {
            val ownedId = value?.text("upload_id")?.toLongOrNull()
            val bytes = if (current) media.image(ownedId?.let { "/api/storage/images/$it" } ?: requireNotNull(url))
                else dropped?.invoke() ?: picker.pick(limit) ?: return@run
            input = withContext(Dispatchers.Default) { bytes.decodeToImageBitmap() }
        }
    }
    val target = if (cropOpen != null) picker.dropTarget(limit, allowDrop && !busy && input == null && !clearing) {
        choose(false, it)
    } else Modifier
    Row(Modifier.fillMaxWidth().then(target), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val frame = Modifier.width(if (cropOpen != null) 86.dp else 70.dp).aspectRatio(if (icon) 1f else .8f)
            .clickable(enabled = !busy, onClickLabel = "Выбрать изображение") { choose(false) }
        if (!icon && url.isNullOrBlank()) Box(frame, contentAlignment = Alignment.Center) {
            Icon(painterResource(Res.drawable.lucide_image), title, Modifier.size(32.dp), tint = Share.colors.muted)
        } else Artwork(url ?: fallback, title, frame, character = true, fit = icon)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            ShareHint(if (icon && url == null && fallback != null) "Используется портрет"
                else if (icon) "Квадрат · до 5 МБ" else "Формат 4 × 5 · до 8 МБ")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ShareTextButton({ choose(false) }, enabled = !busy) {
                    Text(if (url == null) "Выбрать" else "Заменить")
                }
                if (url != null) {
                    ShareTextButton({ choose(true) }, enabled = !busy) { Text("Обрезать") }
                    ShareTextButton({
                        if (immediate) clearing = true else action.run { save(null) }
                    }, enabled = !busy) { Text("Убрать") }
                }
            }
        }
    }
    if (clearing) ShareDialog(onDismissRequest = { clearing = false },
        title = { ShareHeading("Убрать иконку?") },
        text = { Text("В списке персонажей будет виден портрет или инициалы.") },
        confirmButton = { ShareButton({ clearing = false; action.run { save(null) } },
            enabled = !busy, destructive = true) { Text("Убрать") } },
        dismissButton = { ShareTextButton({ clearing = false }) { Text("Отмена") } })
    if (input == null) Feedback(action)
    input?.let { bitmap ->
        DisposableEffect(bitmap) {
            cropOpen?.invoke(true)
            onDispose { cropOpen?.invoke(false) }
        }
        var crop by remember(bitmap) { mutableStateOf(Crop()) }
        val bounds = crop.bounds(bitmap.width, bitmap.height, icon)
        ShareDialog(
            onDismissRequest = { if (!action.busy) input = null },
            title = { ShareHeading(title) },
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Canvas(Modifier.widthIn(max = if (icon) 360.dp else 288.dp).fillMaxWidth()
                        .aspectRatio(if (icon) 1f else .8f).clipToBounds()
                        .pointerInput(bitmap, icon) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val box = crop.bounds(bitmap.width, bitmap.height, icon)
                                val next = Crop((crop.zoom * zoom).coerceIn(1f, 6f),
                                    (box.center.x - pan.x * box.width / size.width) / bitmap.width,
                                    (box.center.y - pan.y * box.height / size.height) / bitmap.height)
                                crop = next
                            }
                        }) {
                        drawImage(bitmap, srcOffset = bounds.topLeft, srcSize = bounds.size,
                            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                            filterQuality = FilterQuality.High)
                    }
                    ShareHint("Переместите изображение и выберите масштаб.")
                    Slider(value = crop.zoom, onValueChange = { crop = crop.copy(zoom = it) },
                        valueRange = 1f..6f, enabled = !busy)
                    Feedback(action)
                }
            },
            confirmButton = {
                ShareButton({
                    action.run {
                        val png = withContext(Dispatchers.Default) { picker.encode(renderPortrait(bitmap, bounds, icon)) }
                        save(png)
                        input = null
                    }
                }, enabled = enabled, busy = action.busy) { Text(if (immediate && url != null) "Заменить" else "Загрузить") }
            },
            dismissButton = { ShareTextButton({ input = null }, enabled = !busy) { Text("Отмена") } },
        )
    }
}
