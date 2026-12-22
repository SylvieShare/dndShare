package ru.dndshare.preview

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*
import kotlin.math.abs

internal class AppNotice(
    val title: String, val message: String, val total: String? = null,
    val key: String? = null, val duration: Int = 6000,
    val action: String? = null, val open: (() -> Unit)? = null,
    val body: (@Composable () -> Unit)? = null,
)

internal class NoticeCenter {
    val entries = mutableStateListOf<AppNotice>()
    fun dismiss(entry: AppNotice) { entries.remove(entry) }
    fun post(entry: AppNotice) {
        if (entry.key != null) entries.removeAll { it.key == entry.key }
        entries.add(entry)
        while (entries.size > 5) entries.removeAt(0)
    }
}

internal val LocalNotices = staticCompositionLocalOf<NoticeCenter> { error("Missing notification host") }

@Composable
internal fun BoxScope.NoticeStack() {
    val center = LocalNotices.current
    val entries = center.entries.toList()
    val scroll = rememberScrollState()
    LaunchedEffect(entries.lastOrNull()) { scroll.scrollTo(0) }
    Column(Modifier.align(Alignment.BottomEnd).safeDrawingPadding().imePadding().padding(12.dp).widthIn(max = 380.dp)
        .verticalScroll(scroll, reverseScrolling = true)) {
        ShareEditorRows(entries, { it }) { entry, _, active ->
            NoticeCard(entry, active) { center.dismiss(entry) }
        }
    }
}

@Composable
private fun NoticeCard(entry: AppNotice, active: Boolean, dismiss: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    var offset by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    val x by animateFloatAsState(offset, if (dragging) snap() else tween(150))
    val progress = remember { Animatable(1f) }
    val paused = hovered || focused || dragging || pressed
    LaunchedEffect(paused, active) {
        if (active && !paused) {
            progress.animateTo(0f, tween((entry.duration * progress.value).toInt(), easing = LinearEasing))
            dismiss()
        }
    }
    val open = entry.open
    val link = if (open == null) Modifier else Modifier.clickable(interaction, LocalIndication.current,
        enabled = active, onClickLabel = entry.action) { dismiss(); open() }
    Surface(Modifier.padding(top = 8.dp).fillMaxWidth().graphicsLayer {
        translationX = x
        alpha = (1f - abs(x) / size.width.coerceAtLeast(1f)).coerceIn(.35f, 1f)
    }.semantics { liveRegion = LiveRegionMode.Polite }
        .hoverable(interaction).pointerInput(entry) {
            detectHorizontalDragGestures(
                onDragStart = { dragging = true },
                onDragCancel = { dragging = false; offset = 0f },
                onDragEnd = {
                    dragging = false
                    if (abs(offset) > size.width * .28f) dismiss() else offset = 0f
                },
            ) { change, distance -> change.consume(); offset += distance }
        }, shape = MaterialTheme.shapes.large, color = Share.colors.popup, contentColor = Share.colors.text,
        border = BorderStroke(1.dp, Share.colors.border), shadowElevation = 8.dp) {
        Column {
            Row(Modifier.fillMaxWidth().then(link).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(entry.title, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    entry.body?.invoke()
                    if (entry.message.isNotBlank()) Text(entry.message, fontSize = 13.sp, lineHeight = 17.sp,
                        maxLines = 4, overflow = TextOverflow.Ellipsis, color = Share.colors.secondary)
                    entry.action?.let { Text(it, color = Share.colors.highlight, fontSize = 12.sp) }
                }
                entry.total?.let { Text(it, Modifier.padding(start = 8.dp), color = Share.colors.highlight,
                    fontWeight = FontWeight.Bold, fontSize = 25.sp) }
                ShareIconButton(dismiss, Modifier.align(Alignment.Top)) {
                    Icon(painterResource(Res.drawable.lucide_x), "Закрыть уведомление", Modifier.size(16.dp))
                }
            }
            val color = Share.colors.accent
            Canvas(Modifier.fillMaxWidth().height(2.dp)) { drawRect(color, size = size.copy(width = size.width * progress.value)) }
        }
    }
}
