package ru.dndshare.preview

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import ru.dndshare.client.character.*
import ru.sylvieshare.ui.*

private val keys = listOf("7", "8", "9", "÷", "4", "5", "6", "×", "1", "2", "3", "−", "C", "0", ".", "+")
private const val operators = "+-−*/×÷"

internal fun calculatorKey(expression: String, key: String): String {
    if (key == "C") return ""
    if (key == "⌫") return expression.dropLast(1)
    val operator = key.single() in operators
    val before = if (operator && expression.lastOrNull()?.let { it in operators } == true)
        expression.dropLast(1) else expression
    if (before.isEmpty() && operator) return expression
    if (key == "." && '.' in before.takeLastWhile { it.isDigit() || it == '.' }) return expression
    val decimal = key == "." && before.lastOrNull()?.isDigit() != true
    val next = before + if (decimal) "0." else key
    return if (next.length <= 200) next else expression
}

@Composable
internal fun SheetCalculator(
    enabled: Boolean,
    maximum: Long,
    actions: @Composable RowScope.(Long?, () -> Unit) -> Unit,
) {
    var expression by remember { mutableStateOf("") }
    val result = remember(expression, maximum) {
        runCatching { arithmeticLongAmount(expression, maximum) }
    }
    val pending = expression.lastOrNull()?.let { it in operators } == true
    val error = result.exceptionOrNull()?.message?.takeUnless { pending }
    val value = result.getOrNull()?.takeIf { enabled && expression.isNotBlank() }
    val shape = MaterialTheme.shapes.small
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().background(Share.colors.background, shape).heightIn(min = 60.dp)
            .padding(start = 12.dp, end = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                val showTotal = expression.any { it in operators } && result.isSuccess
                BasicTextField(expression, { expression = it.take(200).replace(',', '.') },
                    Modifier.fillMaxWidth().semantics { contentDescription = "Выражение" },
                    enabled = enabled, singleLine = true, cursorBrush = SolidColor(Share.colors.highlight),
                    textStyle = MaterialTheme.typography.titleLarge.copy(
                        fontSize = if (showTotal) 14.sp else 23.sp, textAlign = TextAlign.End,
                        color = if (showTotal) Share.colors.secondary else Share.colors.text),
                    decorationBox = { field ->
                        Box(contentAlignment = Alignment.CenterEnd) {
                            if (expression.isEmpty()) Text("0", color = Share.colors.muted, fontSize = 23.sp)
                            field()
                        }
                    })
                if (showTotal) Text("= " + result.getOrThrow(), fontSize = 20.sp,
                    fontWeight = FontWeight.Bold, color = Share.colors.highlight)
            }
            ShareTextButton({ expression = calculatorKey(expression, "⌫") },
                Modifier.semantics { contentDescription = "Стереть последний символ" }, enabled = expression.isNotEmpty()) {
                Icon(painterResource(Res.drawable.lucide_delete), null, Modifier.size(21.dp))
            }
        }
        if (error != null) Text(error, color = Share.colors.danger, fontSize = 13.sp)
        for (row in keys.chunked(4)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (key in row) {
                    val op = key.single() in operators
                    val tint = when {
                        op -> Share.colors.highlight
                        key == "C" -> Share.colors.danger
                        else -> Share.colors.text
                    }
                    Box(Modifier.weight(1f).heightIn(min = 46.dp).clip(shape)
                        .background(if (op) Share.colors.selection else Share.colors.raised)
                        .clickable(enabled = enabled, role = Role.Button) { expression = calculatorKey(expression, key) },
                        contentAlignment = Alignment.Center) {
                        Text(key, color = tint, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            actions(value) { expression = "" }
        }
    }
}

@Composable
internal fun RowScope.CalculatorAction(
    title: String, tint: Color, preview: String?, enabled: Boolean, apply: () -> Unit,
) {
    Column(Modifier.weight(1f).clip(MaterialTheme.shapes.small)
        .background(tint.copy(alpha = if (enabled) .20f else .08f))
        .clickable(enabled = enabled, role = Role.Button, onClick = apply)
        .heightIn(min = 56.dp).padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        BasicText(title, maxLines = 1, autoSize = TextAutoSize.StepBased(9.sp, 14.sp),
            style = MaterialTheme.typography.labelLarge.copy(color = tint.copy(alpha = if (enabled) 1f else .8f)))
        if (preview != null) BasicText(preview, maxLines = 1, autoSize = TextAutoSize.StepBased(8.sp, 13.sp),
            style = MaterialTheme.typography.bodySmall.copy(color = Share.colors.text))
    }
}

@Composable
internal fun HealthCalculator(
    pools: HealthPools, enabled: Boolean, damageLimit: Int = Int.MAX_VALUE, commit: (HealthOperation, Int, () -> Unit) -> Unit,
) {
    SheetCalculator(enabled, Int.MAX_VALUE.toLong()) { amount, clear ->
        val value = amount?.toInt() ?: 0
        val damage = pools.project(HealthOperation.Damage, value.takeIf { it <= damageLimit } ?: 0)
        val healing = pools.project(HealthOperation.Heal, value)
        val temp = pools.project(HealthOperation.Temporary, value)
        CalculatorAction("Урон", Share.colors.danger, damage?.let {
            "→ " + it.current + if (it.temporary > 0) " +" + it.temporary else ""
        }, damage != null) { commit(HealthOperation.Damage, value, clear) }
        CalculatorAction("Лечение", Share.colors.success, healing?.let { "→ " + it.current }, healing != null) {
            commit(HealthOperation.Heal, value, clear)
        }
        CalculatorAction("Временные", Share.colors.info, temp?.let { "→ +" + it.temporary }, temp != null) {
            commit(HealthOperation.Temporary, value, clear)
        }
    }
}
