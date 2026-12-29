package ru.dndshare.preview.characters

import androidx.compose.animation.animateColorAsState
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
import ru.dndshare.preview.HealthGem
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun SheetHealth(
    hp: JsonObject, maximum: Int, readOnly: Boolean = true, open: (() -> Unit)? = null,
) {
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
    val action = if (open == null) Modifier else Modifier.clickable(
        onClickLabel = if (readOnly) "Посмотреть хиты" else "Изменить хиты", onClick = open,
    )
    BoxWithConstraints(Modifier.width(width).height(38.dp).shareGuideAnchor("sheet-health")
        .clip(shape).background(color.copy(alpha = .09f)).border(1.dp, color.copy(alpha = .42f), shape)
        .semantics(mergeDescendants = true) { contentDescription = description }
        .then(action)) {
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
