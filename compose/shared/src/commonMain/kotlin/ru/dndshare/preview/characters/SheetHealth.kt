package ru.dndshare.preview.characters

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.JsonObject
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.number
import ru.dndshare.preview.LocalDieClock
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*
import kotlin.math.sin

@Composable
internal fun SheetHealth(hp: JsonObject, maximum: Int, enabled: Boolean, edit: () -> Unit) {
    val current = hp["current"].number()
    val temporary = hp["temp"].number().coerceAtLeast(0)
    val successes = hp["ds_success"].number().coerceIn(0, 3)
    val failures = hp["ds_failure"].number().coerceIn(0, 3)
    val down = current <= 0
    val fraction = (current.toFloat() / maximum.coerceAtLeast(1)).coerceIn(0f, 1f)
    val color by animateColorAsState(when {
        down -> Color(0xfffc6478)
        fraction <= .33f -> Color(0xffff8068)
        fraction <= .6f -> Color(0xffffbf58)
        else -> Color(0xff52d995)
    }, tween(320))
    val description = buildString {
        append("Хиты $current из $maximum")
        if (temporary > 0) append(", временные +$temporary")
        if (down) {
            append(if (failures == 3) ", смерть" else ", при смерти")
            append(", успехов $successes, провалов $failures")
        }
    }
    val shape = RoundedCornerShape(9.dp)
    val width = if (temporary > 0) 164.dp else 132.dp
    BoxWithConstraints(Modifier.width(width).height(38.dp).shareGuideAnchor("sheet-health")
        .clip(shape).background(color.copy(alpha = .09f)).border(1.dp, color.copy(alpha = .42f), shape)
        .semantics(mergeDescendants = true) { contentDescription = description }
        .clickable(enabled = enabled, onClickLabel = "Изменить хиты", onClick = edit)) {
        val tight = maxWidth < 125.dp
        val tiny = maxWidth < 96.dp
        val showHeart = temporary == 0 || !tiny && !(down && tight)
        Row(Modifier.fillMaxSize().padding(horizontal = if (tight) 4.dp else 7.dp).clearAndSetSemantics {},
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (tight) 3.dp else 5.dp)) {
            if (showHeart) HealthGem(fraction, color, down && failures < 3, tight)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                val label = when {
                    !down -> "$current / $maximum"
                    failures == 3 -> "Смерть"
                    else -> "При смерти"
                }
                BasicText(label, maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(
                    7.sp, if (down) 12.sp else 18.sp),
                    style = MaterialTheme.typography.titleMedium.copy(color = Share.colors.text,
                        fontWeight = FontWeight.Bold, lineHeight = if (down) 15.sp else 21.sp))
                if (down) DeathMarks(successes, failures)
            }
            if (temporary > 0) {
                val ice = Color(0xff86d6ff)
                Row(Modifier.width(this@BoxWithConstraints.maxWidth * (if (tight) .33f else .28f)).height(25.dp)
                    .background(ice.copy(alpha = .14f), RoundedCornerShape(6.dp)).padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    if (!tight) Icon(painterResource(Res.drawable.lucide_shield), null, Modifier.size(13.dp), tint = ice)
                    BasicText("+$temporary", maxLines = 1, softWrap = false,
                        autoSize = TextAutoSize.StepBased(7.sp, 13.sp),
                        style = MaterialTheme.typography.labelMedium.copy(color = ice, fontWeight = FontWeight.Bold))
                }
            }
        }
    }
}

@Composable
private fun DeathMarks(successes: Int, failures: Int) {
    val success = Share.colors.success
    val failure = Share.colors.danger
    Canvas(Modifier.widthIn(max = 64.dp).fillMaxWidth().height(11.dp)) {
        val step = size.width / 7f
        val radius = minOf(step * .34f, 3.dp.toPx())
        for (i in 0..2) {
            for (bad in listOf(false, true)) {
                val center = Offset(step * (i + if (bad) 4.5f else .5f), size.height / 2)
                val ink = if (bad) failure else success
                val active = i < if (bad) failures else successes
                drawCircle(ink, radius, center, style = if (active) Fill else Stroke(1.dp.toPx()))
            }
        }
    }
}

@Composable
private fun HealthGem(fraction: Float, color: Color, pulse: Boolean, tight: Boolean) {
    val clock = LocalDieClock.current
    DisposableEffect(clock) {
        if (clock != null) clock.users++
        onDispose { if (clock != null) clock.users-- }
    }
    val level = animateFloatAsState(fraction, tween(540))
    Spacer(Modifier.size(if (tight) 23.dp else 30.dp).drawWithCache {
        val heart = Path().apply {
            moveTo(16f, 7f)
            lineTo(11f, 3f)
            lineTo(5f, 4f)
            lineTo(1.5f, 9f)
            lineTo(2.5f, 16f)
            lineTo(16f, 29f)
            lineTo(29.5f, 16f)
            lineTo(30.5f, 9f)
            lineTo(27f, 4f)
            lineTo(21f, 3f)
            close()
        }
        val shine = Path().apply {
            moveTo(0f, 0f)
            lineTo(18f, 0f)
            lineTo(7f, 17f)
            lineTo(0f, 15f)
            close()
        }
        val facet = Path().apply {
            moveTo(26f, 7f)
            lineTo(32f, 10f)
            lineTo(32f, 30f)
            lineTo(16f, 30f)
            close()
        }
        val liquid = Path()
        val rim = Stroke(1.45f, join = StrokeJoin.Round)
        val unit = size.minDimension / 32f
        onDrawBehind {
            val time = clock?.seconds ?: 0f
            val beat = if (pulse) (1f + sin(time * 4f)) * .5f else 0f
            val fill = level.value
            scale(unit, unit, Offset.Zero) {
                drawPath(heart, Color(0xff161622))
                clipPath(heart) {
                    drawRect(color.copy(alpha = .13f + beat * .26f))
                    if (fill > 0f) {
                        val y = 28f - 26f * fill
                        val wave = sin(time * 2.5f) * 1.8f
                        liquid.reset()
                        liquid.moveTo(0f, y)
                        liquid.cubicTo(9f, y + wave, 22f, y - wave, 32f, y)
                        liquid.lineTo(32f, 32f)
                        liquid.lineTo(0f, 32f)
                        liquid.close()
                        drawPath(liquid, color)
                        drawPath(liquid, Color.White.copy(alpha = .52f), style = Stroke(.8f))
                        for (i in 0..2) {
                            val phase = (time * .32f + i * .31f) % 1f
                            drawCircle(Color.White.copy(alpha = .55f * sin(phase * 3.14159f).coerceIn(0f, 1f)),
                                .85f, Offset(10f + i * 5f, 24f - phase * (24f - y)))
                        }
                    }
                    drawPath(shine, Color.White.copy(alpha = .2f))
                    drawPath(facet, Color.Black.copy(alpha = .19f))
                    drawLine(Color.White.copy(alpha = .75f), Offset(5f, 10f), Offset(8f, 6f), 1.4f, StrokeCap.Round)
                }
                drawPath(heart, Color(0xff12121c), style = Stroke(3f, join = StrokeJoin.Round))
                drawPath(heart, color, style = rim)
            }
        }
    })
}
