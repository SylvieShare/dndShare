package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun DndConditionChips(
    values: JsonObject, edition: String, showInactive: Boolean, open: ((DndCondition) -> Unit)?,
) {
    val conditions = DndCondition.entries.filter { showInactive || it.active(values) }
    if (conditions.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (condition in conditions) {
            val active = condition.active(values)
            val color = when {
                !active -> Share.colors.secondary
                condition == DndCondition.Exhaustion -> Share.colors.danger
                else -> Share.colors.highlight
            }
            val icon = if (condition == DndCondition.Exhaustion) Res.drawable.lucide_moon else Res.drawable.lucide_sparkles
            val label = condition.title(edition)
            val title = if (condition == DndCondition.Exhaustion && active)
                "$label · ${DndExhaustion.read(values[condition.field]).level}" else label
            ShareTile(onClick = open?.let { { it(condition) } },
                color = color.copy(alpha = if (active) .12f else .08f),
                padding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(painterResource(icon), null, Modifier.size(18.dp), tint = color)
                    Text(title, color = color, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
internal fun DndConditionEditor(
    condition: DndCondition, edition: String, original: JsonElement?, enabled: Boolean, close: () -> Unit,
    feedback: (@Composable () -> Unit)? = null, commit: (JsonElement) -> Unit,
) {
    val initial = remember(original) { DndExhaustion.read(original) }
    var exhaustion by remember(original) { mutableStateOf(initial) }
    val inspired = inspirationActive(original)
    var inspiration by remember(original) { mutableStateOf(inspired) }
    val changed = if (condition == DndCondition.Exhaustion) exhaustion != initial else inspiration != inspired
    FormDialog(onDismissRequest = close, scrollable = true, title = { ShareHeading(condition.title(edition)) },
        confirmButton = {
            ShareButton({
                commit(if (condition == DndCondition.Exhaustion) exhaustion.document else JsonPrimitive(inspiration))
            }, enabled = changed && enabled) { Text("Сохранить") }
        },
        dismissButton = { ShareTextButton(close) { Text("Отмена") } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (condition == DndCondition.Inspiration) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (inspiration) "Вдохновение есть" else "Нет вдохновения", Modifier.weight(1f))
                        ShareSwitch(inspiration, { inspiration = it }, enabled = enabled)
                    }
                    ShareHint(if (edition == "2024") "Перебросьте одну кость и используйте новый результат."
                        else "Преимущество на один бросок атаки, проверку или спасбросок.")
                } else ExhaustionFields(exhaustion, edition, enabled) { exhaustion = it }
                feedback?.invoke()
            }
        })
}

@Composable
private fun ExhaustionFields(exhaustion: DndExhaustion, edition: String, enabled: Boolean, change: (DndExhaustion) -> Unit) {
    var custom by remember { mutableStateOf(false) }
    if (custom) ShareCounter("Максимальный уровень", exhaustion.maximum, 1..20, enabled = enabled) { change(exhaustion.withMaximum(it)) }
    else ShareCounter("Уровень истощения", exhaustion.level, 0..exhaustion.maximum, enabled = enabled) { change(exhaustion.withLevel(it)) }
    for (index in 0 until exhaustion.maximum) key(index) {
        val label = "Уровень ${index + 1}"
        val detail = exhaustion.description(index, edition)
        if (custom) {
            val text = exhaustion.customDescription(index)
            ShareLabeledField(text,{ change(exhaustion.withDescription(index,it)) },label,
                hint = detail.takeIf { text.isEmpty() },enabled = enabled)
        }
        else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val color = if (index < exhaustion.level) Share.colors.danger else Share.colors.secondary
            Text((index + 1).toString(), Modifier.width(22.dp), color = color, style = MaterialTheme.typography.labelLarge)
            Text(detail, color = color, style = MaterialTheme.typography.bodyMedium)
        }
    }
    ShareTextButton({ custom = !custom }) { Text(if (custom) "К уровням" else "Настроить уровни") }
}
