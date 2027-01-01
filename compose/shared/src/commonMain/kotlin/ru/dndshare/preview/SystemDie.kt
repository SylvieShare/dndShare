package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import kotlinx.serialization.json.JsonObject
import ru.dndshare.client.character.*
import ru.dndshare.client.model.text
import ru.sylvieshare.ui.Share
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import ru.sylvieshare.ui.LocalSharePageVisible
import kotlin.math.sin

/** One clock per client. Only drawing reads the phase. */
internal class DieClock {
    var users by mutableIntStateOf(0)
    var seconds by mutableFloatStateOf(0f)
}

internal val LocalDieClock = staticCompositionLocalOf<DieClock?> { null }

/** A precomposed page keeps its state but does not subscribe to animation frames. */
@Composable
internal fun animationClock(enabled: Boolean = true): DieClock? {
    val clock = if (enabled && LocalSharePageVisible.current) LocalDieClock.current else null
    DisposableEffect(clock) {
        if (clock != null) clock.users++
        onDispose { if (clock != null) clock.users-- }
    }
    return clock
}

@Composable
internal fun rememberDieClock(): DieClock {
    val clock = remember { DieClock() }
    val active by remember { derivedStateOf { clock.users > 0 } }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        val motion = currentCoroutineContext()[MotionDurationScale]
        var last = withFrameNanos { it }
        while (isActive) {
            val scale = motion?.scaleFactor ?: 1f
            if (scale <= 0f) {
                delay(500)
                last = withFrameNanos { it }
            } else {
                withFrameNanos { now ->
                    clock.seconds += ((now - last) / 1_000_000_000f).coerceIn(0f, .1f) / scale
                    last = now
                }
                delay(25)
            }
        }
    }
    return clock
}

private fun dieColor(sides: Int) = when (sides) {
    4 -> Color(0xffef744b)
    6 -> Color(0xfff0b52d)
    8 -> Color(0xff4fa9ed)
    10 -> Color(0xff9361ee)
    12 -> Color(0xff45cf87)
    100 -> Color(0xff2bc5bc)
    else -> Color(0xffed619c)
}

private fun polygon(vararg xy: Float) = Path().apply {
    moveTo(xy[0], xy[1])
    for (i in 2 until xy.size step 2) lineTo(xy[i], xy[i + 1])
    close()
}

private fun silhouette(sides: Int) = when (sides) {
    4 -> polygon(28f,4f, 52f,49f, 4f,49f)
    6 -> Path().apply { addRoundRect(RoundRect(Rect(6f,6f,50f,50f), CornerRadius(6f))) }
    8 -> polygon(28f,3.8f, 52f,28f, 28f,52f, 4f,28f)
    10, 100 -> polygon(28f,4f, 51f,23f, 28f,52f, 5f,23f)
    12 -> polygon(28f,4f, 51f,21f, 42f,49f, 14f,49f, 5f,21f)
    else -> polygon(28f,4f, 49f,16f, 49f,40f, 28f,52f, 7f,40f, 7f,16f)
}

private val arrow = polygon(28f,12f, 42f,29f, 33f,29f, 33f,42f, 23f,42f, 23f,29f, 14f,29f)
private val ink = Color(0xff10111d)

@Composable
fun DiceSurface(content: @Composable ((String, DiceResult) -> Unit) -> Unit) {
    val notices = remember { NoticeCenter() }
    CompositionLocalProvider(LocalDieClock provides rememberDieClock(), LocalNotices provides notices) {
        Box(Modifier.fillMaxSize()) {
            content(notices::roll)
            NoticeStack()
        }
    }
}

@Composable
fun SystemDie(
    sides: Int, size: Dp, face: Int? = sides, tint: Color = dieColor(sides),
    modifier: Modifier = Modifier, mode: String? = null, animated: Boolean = true,
) {
    val clock = if (animated) animationClock() else null
    val text = face?.toString().orEmpty()
    val spoken = when (mode) {
        "advantage" -> "Преимущество"
        "disadvantage" -> "Помеха"
        else -> if (face == null || face == sides) "d$sides" else "d$sides · $face"
    }
    Box(modifier.size(size).clearAndSetSemantics { contentDescription = spoken }.drawWithCache {
        val path = silhouette(sides)
        val surface = Path()
        val liquid = Path()
        val rim = Stroke(5f, join = StrokeJoin.Round)
        val edge = Stroke(2.4f, join = StrokeJoin.Round)
        val reflection = polygon(0f,0f, 49f,0f, 9f,45f, 0f,48f)
        val facet = polygon(0f,56f, 56f,34f, 56f,56f)
        val unit = this.size.minDimension / 56f
        val seed = (sides * .23f + (face ?: 0) * .17f) % 4f
        onDrawBehind {
            val time = (clock?.seconds ?: 0f) + seed
            scale(unit, unit, Offset.Zero) {
                drawPath(path, tint.copy(alpha = .92f), style = rim)
                drawPath(path, ink)
                clipPath(path) {
                    val water = (if (sides == 6) 10f else 8f) + .65f * sin(time * 1.7f)
                    val wave = 1.6f * sin(time * 1.65f + seed)
                    fun Path.drawSurface() {
                        reset()
                        moveTo(0f, water)
                        cubicTo(16f, water + wave, 40f, water - wave, 56f, water)
                    }
                    surface.drawSurface()
                    liquid.drawSurface()
                    liquid.lineTo(56f, 56f)
                    liquid.lineTo(0f, 56f)
                    liquid.close()
                    drawPath(liquid, tint)
                    drawPath(reflection, Color.White.copy(alpha = .11f))
                    drawPath(facet, ink.copy(alpha = .14f))
                    drawPath(surface, Color.White.copy(alpha = .34f), style = Stroke(1.05f))
                    clipPath(liquid) {
                        for (i in 0..2) {
                            val phase = (time / (3.15f + i * .35f) + .36f * i) % 1f
                            val x = 16f + i * 12f + sin(time * 2f + i) * 1.2f
                            val y = 49f - 38f * phase
                            val alpha = sin(phase * 3.14159f).coerceIn(0f, 1f)
                            val radius = (1.45f + .38f * i) * (.8f + phase * .3f)
                            drawCircle(Color.White.copy(alpha = .45f * alpha), radius, Offset(x, y))
                        }
                    }
                }
                drawPath(path, ink.copy(alpha = .89f), style = edge)
                if (mode != null) rotate(if (mode == "advantage") 0f else 180f, Offset(28f,28f)) {
                    drawPath(arrow, ink, style = Stroke(3f, join = StrokeJoin.Round))
                    drawPath(arrow, Color.White)
                }
            }
        }
    }, contentAlignment = Alignment.Center) {
        if (face != null && mode == null) {
            val density = LocalDensity.current
            val units = when {
                sides == 4 -> 20f
                text.length >= 3 -> 15f
                text.length == 2 -> 20f
                else -> 25f
            }
            val font = with(density) { (size * (units / 56f)).toSp() }
            val stroke = with(density) { (size * (if (text.length >= 3) .044f else .055f)).toPx() }
            val offset = when (sides) { 4 -> .145f; 12 -> .045f; else -> 0f }
            val style = MaterialTheme.typography.bodyMedium.copy(fontSize = font, lineHeight = font,
                letterSpacing = with(density) { 0.dp.toSp() }, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
            Box(Modifier.offset(y = size * offset), contentAlignment = Alignment.Center) {
                Text(text, color = ink, style = style.copy(drawStyle = Stroke(stroke)), maxLines = 1, softWrap = false)
                Text(text, color = Color.White, style = style, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
internal fun RolledDice(parts: List<JsonObject>, limit: Int = 8, motion: RollMotion? = null, fallbackColor: String = "") {
    if (parts.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        var visible = 0
        for ((index, part) in parts.withIndex()) {
            if (visible >= limit) { Text("…"); break }
            val sign = part.text("sign")
            if (index > 0 || sign == "-") Text(sign, Modifier.padding(top = 8.dp))
            if (part.text("kind") == "dice") {
                val dropped = part["dropped"].arrayValue().map { it.number() }
                for ((i, roll) in part["rolls"].arrayValue().withIndex()) {
                    if (visible++ >= limit) { Text("…"); break }
                    val discarded = i in dropped
                    val color = Share.colors.secondary
                    Box(Modifier.rollTumble(motion).alpha(if (discarded) .42f else 1f).drawWithContent {
                        drawContent()
                        if (discarded) drawLine(color, androidx.compose.ui.geometry.Offset(0f, size.height),
                            androidx.compose.ui.geometry.Offset(size.width, 0f), 1.5.dp.toPx())
                    }) {
                        val sides=part["sides"].number(20)
                        SystemDie(sides,37.dp,roll.number(),colorFromHex(part.text("color").ifBlank { fallbackColor },dieColor(sides)))
                    }
                }
            } else {
                visible++
                Text(part["value"].number().toString(), Modifier.padding(top = 8.dp), fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
internal fun FallbackRollDice(roll: SheetRollResult) {
    val kept = roll.selected?.let { roll.rolls.indexOf(it) } ?: -1
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        for ((i, face) in roll.rolls.take(3).withIndex()) {
            val rejected = kept >= 0 && i != kept
            Box(Modifier.alpha(if (rejected) .42f else 1f)) { SystemDie(20, 37.dp, face) }
        }
        if (roll.bonus != 0) Text(signed(roll.bonus), fontWeight = FontWeight.Bold)
    }
}
