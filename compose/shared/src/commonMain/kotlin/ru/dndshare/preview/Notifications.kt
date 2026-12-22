package ru.dndshare.preview

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.delay
import kotlin.time.TimeSource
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
import ru.dndshare.client.character.DiceResult
import ru.dndshare.client.character.number
import ru.sylvieshare.ui.*
import kotlin.math.abs

internal class AppNotice(
    val title: String, val message: String, val total: String? = null,
    val key: String? = null, val duration: Int = 6000,
    val action: String? = null, val open: (() -> Unit)? = null,
    val body: (@Composable () -> Unit)? = null,
    val singleDie: Int? = null,
)

internal class NoticeCenter {
    val entries = mutableStateListOf<AppNotice>()
    fun dismiss(entry: AppNotice) { entries.remove(entry) }
    fun roll(formula: String, result: DiceResult) {
        val single = result.parts.singleOrNull()?.get("sides").number().takeIf {
            it > 0 && result.dice.singleOrNull() == result.total
        }
        post(AppNotice("Бросок · $formula", "", result.total.toString(), singleDie = single,
            body = { RolledDice(result.parts) }))
    }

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
    // Retain a departing card only for the duration of its exit transition.
    val mounted = remember(center) { mutableStateListOf<AppNotice>() }
    SideEffect { for (entry in entries) if (entry !in mounted) mounted.add(entry) }
    LaunchedEffect(entries.lastOrNull()) { scroll.scrollTo(0) }
    Column(Modifier.align(Alignment.BottomEnd).safeDrawingPadding().imePadding().padding(12.dp)
        .widthIn(max = 380.dp).verticalScroll(scroll, reverseScrolling = true)) {
        for (entry in mounted) key(entry) {
            val state = remember { MutableTransitionState(false) }
            val active = entry in entries
            state.targetState = active
            LaunchedEffect(state.isIdle, active) {
                if (!active && state.isIdle) mounted.remove(entry)
            }
            var swiped by remember { mutableStateOf(false) }
            val origin = TransformOrigin(.88f, 1f)
            val exit = if (swiped) fadeOut(tween(160)) else
                fadeOut(tween(175)) + slideOutVertically(tween(205, easing = FastOutLinearInEasing)) { it / 5 } +
                    scaleOut(tween(205), targetScale = .94f, transformOrigin = origin)
            AnimatedVisibility(
                visibleState = state,
                enter = fadeIn(tween(200)) + slideInVertically(tween(310, easing = LinearOutSlowInEasing)) { it / 3 } +
                    scaleIn(tween(285, easing = LinearOutSlowInEasing), initialScale = .93f, transformOrigin = origin) +
                    expandVertically(tween(270), expandFrom = Alignment.Bottom, clip = false),
                exit = exit + shrinkVertically(tween(205, delayMillis = 55), shrinkTowards = Alignment.Bottom, clip = false),
            ) {
                NoticeCard(entry, active, onSwipe = { swiped = true }) { center.dismiss(entry) }
            }
        }
    }
}

@Composable
private fun NoticeCard(entry: AppNotice, active: Boolean, onSwipe: () -> Unit, dismiss: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    var offset by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    val x by animateFloatAsState(offset, when {
        dragging -> snap()
        leaving -> tween(170, easing = FastOutLinearInEasing)
        else -> spring(dampingRatio = .82f, stiffness = 520f)
    })
    val progress = remember { mutableFloatStateOf(1f) }
    val paused = hovered || focused || dragging || pressed
    // Lifetime uses wall time independently of the platform animation duration scale.
    LaunchedEffect(paused, active) {
        if (active && !paused) {
            val start = TimeSource.Monotonic.markNow()
            val remaining = progress.floatValue
            while (progress.floatValue > 0f) {
                delay(32)
                progress.floatValue = (remaining - start.elapsedNow().inWholeMilliseconds.toFloat() / entry.duration)
                    .coerceAtLeast(0f)
            }
            dismiss()
        }
    }
    val open = entry.open
    val link = if (open == null) Modifier else Modifier.clickable(interaction, LocalIndication.current,
        enabled = active, onClickLabel = entry.action ?: "Открыть результат") { dismiss(); open() }
    Surface(Modifier.padding(top = 8.dp).fillMaxWidth().graphicsLayer {
        translationX = x
        alpha = (1f - abs(x) / size.width.coerceAtLeast(1f)).coerceIn(.35f, 1f)
    }.semantics { liveRegion = LiveRegionMode.Polite }
        .hoverable(interaction).pointerInput(entry, active) {
            if (active) detectHorizontalDragGestures(
                onDragStart = { dragging = true },
                onDragCancel = { dragging = false; offset = 0f },
                onDragEnd = {
                    dragging = false
                    if (abs(offset) > size.width * .28f) {
                        leaving = true
                        offset = if (offset > 0f) size.width.toFloat() else -size.width.toFloat()
                        onSwipe()
                        dismiss()
                    } else offset = 0f
                },
            ) { change, distance -> change.consume(); offset += distance }
        }, shape = MaterialTheme.shapes.large, color = Share.colors.popup, contentColor = Share.colors.text,
        border = BorderStroke(1.dp, Share.colors.outline), shadowElevation = 8.dp) {
        Column(Modifier.fillMaxWidth().then(link)) {
            if (entry.total != null) {
                RollNoticeContent(entry, active, dismiss)
            } else {
                Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(entry.title, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        entry.body?.invoke()
                        if (entry.message.isNotBlank()) Text(entry.message, fontSize = 13.sp, lineHeight = 17.sp,
                            maxLines = 4, overflow = TextOverflow.Ellipsis, color = Share.colors.secondary)
                        entry.action?.let { Text(it, color = Share.colors.highlight, fontSize = 12.sp) }
                    }
                    CloseNotice(active, dismiss)
                }
            }
            val color = Share.colors.highlight
            Canvas(Modifier.fillMaxWidth().height(2.dp)) {
                drawRect(color.copy(alpha = .09f))
                drawRect(color.copy(alpha = .78f), size = size.copy(width = size.width * progress.floatValue))
            }
        }
    }
}

@Composable
private fun CloseNotice(active: Boolean, dismiss: () -> Unit) {
    ShareIconButton(dismiss, enabled = active) {
        Icon(painterResource(Res.drawable.lucide_x), "Закрыть уведомление", Modifier.size(16.dp),
            tint = Share.colors.secondary)
    }
}

@Composable
private fun RollNoticeContent(entry: AppNotice, active: Boolean, dismiss: () -> Unit) {
    val total = requireNotNull(entry.total)
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(Unit) { reveal.animateTo(1f, tween(245, delayMillis = 80, easing = LinearOutSlowInEasing)) }
    val resultMotion = Modifier.graphicsLayer {
        val factor = .78f + .22f * reveal.value
        scaleX = factor
        scaleY = factor
        alpha = reveal.value
    }
    if (entry.singleDie != null) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(entry.title, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            SystemDie(entry.singleDie, 52.dp, total.toInt(), modifier = resultMotion)
            CloseNotice(active, dismiss)
        }
        return
    }
    Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(entry.title, Modifier.weight(1f).padding(vertical = 6.dp),
            fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        CloseNotice(active, dismiss)
    }
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            entry.body?.invoke()
            if (entry.message.isNotBlank()) Text(entry.message, fontSize = 12.sp, lineHeight = 16.sp,
                maxLines = 3, overflow = TextOverflow.Ellipsis, color = Share.colors.secondary)
        }
        Box(resultMotion.width(if (total.length > 3) 86.dp else 60.dp).height(48.dp)
            .clip(MaterialTheme.shapes.medium).background(Share.colors.selection),
            contentAlignment = Alignment.Center) {
            BasicText(total, Modifier.fillMaxWidth().padding(horizontal = 4.dp), maxLines = 1, softWrap = false,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center, color = Share.colors.highlight, lineHeight = 32.sp),
                autoSize = TextAutoSize.StepBased(10.sp, 28.sp))
        }
    }
}
