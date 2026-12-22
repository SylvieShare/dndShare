package ru.dndshare.preview.characters

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.DiceResult
import ru.dndshare.client.character.rollDice
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun HeaderDice(close: () -> Unit) {
    var expression by remember { mutableStateOf("1d20") }
    var result by remember { mutableStateOf<DiceResult?>(null) }
    var invalid by remember { mutableStateOf(false) }
    fun roll(formula: String) {
        val value = runCatching { rollDice(formula.lowercase().replace('к', 'd')) }.getOrNull()
        invalid = value == null
        result = value
    }
    ShareActionMenu(close, anchor = ShareMenuAnchor.Pointer, width = 338.dp,
        header = {
            Row(Modifier.fillMaxWidth().padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                ShareHeading("Кубики", Modifier.weight(1f))
                ShareIconButton(shareMenuExitAction(close)) {
                    Icon(painterResource(Res.drawable.lucide_x), "Закрыть", Modifier.size(18.dp))
                }
            }
        }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (group in listOf(listOf(4,6,8,10), listOf(12,20,100))) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    group.forEach { sides ->
                        val label = "d$sides"
                        ShareTile(Modifier.weight(1f), onClick = { roll(label) },
                            selected = result?.formula == label, color = Share.colors.raised,
                            padding = PaddingValues(0.dp)) {
                            Row(Modifier.fillMaxWidth().height(50.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center) {
                                DieSymbol(sides)
                                Spacer(Modifier.width(4.dp))
                                Text(label, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                        }
                    }
                }
            }
            ShareMenuDivider()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShareField(expression, { expression = it.take(80); invalid = false }, Modifier.weight(1f),
                    singleLine = true, label = { Text("Формула") })
                ShareButton({ roll(expression) }, enabled = expression.isNotBlank()) { Text("Бросить") }
            }
            if (invalid) ShareHint("Проверьте формулу броска")
            AnimatedContent(result, label = "Dice result") { shown ->
                if (shown != null) Column(Modifier.fillMaxWidth()) {
                    ShareValueRow(shown.formula, shown.total.toString(), filled = true)
                    if (shown.dice.size > 1) ShareHint(shown.dice.joinToString(" + "))
                }
            }
        }
    }
}

// Silhouettes and colours follow the system dice in the sheet.
@Composable
private fun DieSymbol(sides: Int) {
    val tint = when (sides) {
        4 -> Color(0xffe07b54)
        6 -> Color(0xffe0c454)
        8 -> Color(0xff7ab8e8)
        10 -> Color(0xffa07ae8)
        12 -> Color(0xff7ae8a0)
        20 -> Color(0xffe87a9f)
        else -> Color(0xff55c9c2)
    }
    Canvas(Modifier.size(21.dp).padding(2.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(1.4.dp.toPx())
        val fill = tint.copy(alpha = .28f)
        if (sides == 6) {
            val radius = CornerRadius(w * .16f)
            drawRoundRect(fill, cornerRadius = radius)
            drawRoundRect(tint, cornerRadius = radius, style = stroke)
        } else {
            val shape = Path().apply {
                moveTo(w * .5f, 0f)
                when (sides) {
                    4 -> { lineTo(w, h); lineTo(0f, h) }
                    12 -> {
                        lineTo(w, h * .38f)
                        lineTo(w * .81f, h)
                        lineTo(w * .19f, h)
                        lineTo(0f, h * .38f)
                    }
                    20 -> {
                        lineTo(w * .94f, h * .25f)
                        lineTo(w * .94f, h * .75f)
                        lineTo(w * .5f, h)
                        lineTo(w * .06f, h * .75f)
                        lineTo(w * .06f, h * .25f)
                    }
                    else -> {
                        val mid = if (sides == 8) h * .5f else h * .39f
                        lineTo(w, mid)
                        lineTo(w * .5f, h)
                        lineTo(0f, mid)
                    }
                }
                close()
            }
            drawPath(shape, fill)
            drawPath(shape, tint, style = stroke)
        }
    }
}
