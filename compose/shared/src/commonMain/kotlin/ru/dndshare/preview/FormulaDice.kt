package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.sylvieshare.ui.Share

internal val LocalRollPress = staticCompositionLocalOf<State<Float>?> { null }

private val diePattern = Regex("""(\d*)d(\d+)""", RegexOption.IGNORE_CASE)
internal val formulaDamageTag = Regex("""\{([^|}]*)(?:\|([^}]*))?\}""")
private val expressionToken = Regex("""\d*d\d+(?:\{[^}]*\})?|\{[^}]*\}|[+\-−*×]|[^+\-−*×{}]+""", RegexOption.IGNORE_CASE)

internal fun colorFromHex(value: String, fallback: Color): Color {
    val code = value.removePrefix("#").takeIf { it.length==6 }?.toIntOrNull(16)
    return if (code == null) fallback else Color(code or 0xff000000.toInt())
}

@Composable
internal fun FormulaOperator(symbol: String, compact: Boolean = false) {
    Text(symbol, fontSize = if (compact) 14.sp else 21.sp, lineHeight = if (compact) 17.sp else 22.sp, color = Share.colors.secondary,
        fontWeight = FontWeight.SemiBold)
}

/** Operators get their own space, including inside formulas with several dice. */
@Composable
internal fun DiceExpression(
    expression: String, tint: Color = Share.colors.text, dieTint: Color = Color.Unspecified, compact: Boolean = false,
) {
    val press = LocalRollPress.current
    val dieSize = when {
        compact -> 24.dp
        press != null -> 42.dp
        else -> 37.dp
    }
    val formula = expression.replace(Regex("""\s+"""), "")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        @Composable fun number(text: String, count: Boolean = false) {
            Text(text, fontSize = if (compact) 16.sp else if (count) 20.sp else (WeaponValueSize.value + 2).sp,
                lineHeight = if (compact) 19.sp else if (count) 22.sp else 34.sp, color = tint, fontWeight = FontWeight.Bold)
        }
        for (match in expressionToken.findAll(formula)) {
            val token = match.value
            val type = formulaDamageTag.find(token)
            val die = diePattern.matchEntire(token.substringBefore('{'))
            val sides = die?.groupValues?.get(2)?.toIntOrNull()
            when {
                token == "+" -> FormulaOperator("+", compact)
                token == "-" || token == "−" -> FormulaOperator("−", compact)
                token == "*" || token == "×" -> FormulaOperator("×", compact)
                sides != null -> {
                    val count = die.groupValues[1].toIntOrNull() ?: 1
                    if (count != 1) {
                        number(count.toString(), count = true)
                        FormulaOperator("×", compact)
                    }
                    val color = colorFromHex(type?.groupValues?.get(2).orEmpty(), dieTint)
                    val motion = if (press == null) Modifier else Modifier.graphicsLayer {
                        scaleX = 1f + .08f * press.value
                        scaleY = scaleX
                    }
                    if (color == Color.Unspecified) SystemDie(sides, dieSize, modifier = motion)
                    else SystemDie(sides, dieSize, tint = color, modifier = motion)
                }
                type == null -> number(token)
            }
        }
    }
}
