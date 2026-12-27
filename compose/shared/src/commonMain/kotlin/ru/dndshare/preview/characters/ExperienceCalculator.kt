package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.preview.CalculatorAction
import ru.dndshare.preview.SheetCalculator
import ru.sylvieshare.ui.*

private val thresholds = listOf(0, 300, 900, 2700, 6500, 14000, 23000, 34000, 48000, 64000,
    85000, 100000, 120000, 140000, 165000, 195000, 225000, 265000, 305000, 355000)

@Composable
internal fun ExperienceCalculator(editor: SheetEditor, advance: ((Int) -> Unit)?) {
    val levels = editor.sheet.values["lvl"].objectValue()
    val level = levels["level"].number(1).coerceIn(1, 20)
    val experience = levels["exp"].number().coerceAtLeast(0)
    val target = thresholds.getOrNull(level)
    var confirm by remember(level, experience) { mutableStateOf(false) }
    ShareValueRow("Уровень $level", if (target == null) "$experience опыта" else "$experience / $target")
    if (target != null) {
        val start = thresholds[level - 1]
        LinearProgressIndicator(progress = { ((experience - start).toFloat() / (target - start)).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(), color = Share.colors.highlight, trackColor = Share.colors.raised)
        ShareHint(if (experience >= target) "Можно повысить уровень" else "До следующего уровня · " + (target - experience))
    }
    SheetCalculator(editor.enabled, Int.MAX_VALUE.toLong()) { value, clear ->
        fun set(next: Long?) {
            if (next == null || next !in 0L..Int.MAX_VALUE.toLong()) return
            editor.checked(clear) {
                val exp = JsonPrimitive(next.toInt())
                listOf(if (editor.sheet.values["lvl"] is JsonObject)
                    SheetPatch(path = sheetPath("values", "lvl", "exp"), value = exp)
                else SheetPatch(path = sheetPath("values", "lvl"), value = buildJsonObject {
                    put("level", level)
                    put("exp", exp)
                }))
            }
        }
        val less = value?.let { (experience - it).coerceAtLeast(0) }
        val more = value?.let { experience + it }
        CalculatorAction("Убавить", Share.colors.danger, less?.let { "→ $it" },
            less != null && less < experience) { set(less) }
        CalculatorAction("Задать", Share.colors.highlight, value?.let { "→ $it" },
            value != null && value != experience.toLong()) { set(value) }
        CalculatorAction("Добавить", Share.colors.success, more?.let { "→ $it" },
            more != null && more > experience && more <= Int.MAX_VALUE) { set(more) }
    }
    if (target == null) ShareHint("Максимальный уровень")
    else if (advance != null) {
        ShareSecondaryButton({
            if (experience >= target) advance(experience) else confirm = true
        }, modifier = Modifier.fillMaxWidth()) { Text("Перейти на ${level + 1}-й уровень") }
        if (confirm) ShareDialog(onDismissRequest = { confirm = false },
            title = { ShareHeading("Добавить недостающий опыт?") },
            text = { Text("Ещё ${target - experience} опыта. Очки сохранятся вместе с новым уровнем после подтверждения повышения.") },
            confirmButton = { ShareButton({ confirm = false; advance(target) }) { Text("Продолжить") } },
            dismissButton = { ShareTextButton({ confirm = false }) { Text("Отмена") } })
    }
}
