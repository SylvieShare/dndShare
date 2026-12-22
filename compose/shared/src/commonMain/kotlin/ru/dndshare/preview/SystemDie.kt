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
internal fun SystemDie(
    sides: Int, size: Dp, face: Int? = sides, tint: Color = dieColor(sides),
    modifier: Modifier = Modifier, mode: String? = null,
) {
    val text = face?.toString().orEmpty()
    val spoken = when (mode) {
        "advantage" -> "Преимущество"
        "disadvantage" -> "Помеха"
        else -> if (face == null || face == sides) "d$sides" else "d$sides · $face"
    }
    Box(modifier.size(size).clearAndSetSemantics { contentDescription = spoken }.drawWithCache {
        val path = silhouette(sides)
        val edge = Stroke(1.7f, join = StrokeJoin.Round)
        val unit = this.size.minDimension / 56f
        onDrawBehind {
            scale(unit, unit, Offset.Zero) {
                drawPath(path, tint)
                drawPath(path, lerp(tint, ink, .55f), style = edge)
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
                text.length == 2 -> 22f
                else -> 28f
            }
            val font = with(density) { (size * (units / 56f)).toSp() }
            val offset = when (sides) { 4 -> .145f; 12 -> .045f; else -> 0f }
            val style = MaterialTheme.typography.bodyMedium.copy(fontSize = font, lineHeight = font,
                letterSpacing = with(density) { 0.dp.toSp() }, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
            Box(Modifier.offset(y = size * offset), contentAlignment = Alignment.Center) {
                Text(text, color = if (tint.luminance() >= .20f) ink else Color.White,
                    style = style, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
internal fun RolledDice(parts: List<JsonObject>, limit: Int = 8, motion: RollMotion? = null) {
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
                    }) { SystemDie(part["sides"].number(20), 37.dp, roll.number()) }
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
