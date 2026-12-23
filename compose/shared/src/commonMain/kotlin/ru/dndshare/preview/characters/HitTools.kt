package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

import kotlin.math.*

@Composable
internal fun HitTools(editor: SheetEditor,hp: JsonObject,maximum: Int) {
    val sheet = editor.sheet
    val current = hp["current"].number()
    val temporary = hp["temp"].number().coerceAtLeast(0)
    val base = hp["max"].objectValue()["base"].number(hp["max"].number())
    val pools = sheet.hitPools()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SheetHealth(hp, maximum, false) {}
        Spacer(Modifier.weight(1f))
        if (maximum != base) Text("База $base · " + signed(maximum - base), color = Share.colors.secondary, fontSize = 13.sp)
    }
    if (current<=0) {
        HorizontalDivider(color=Share.colors.border)
        ShareHeading("Спасброски от смерти")
        for ((field,title) in listOf("ds_success" to "Успехи","ds_failure" to "Провалы")) {
            val marks = hp[field].number()
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(title,Modifier.weight(1f))
                for (n in 1..3) ShareChip(n<=marks,{
                    editor.edit {
                        val next = deathSaveChange(hp,field,n)
                        next.filter { (k,v) -> hp[k]!=v }.map { (k,v) ->
                            SheetPatch(path=sheetPath("values","hp",k),value=v)
                        }
                    }
                },enabled=editor.enabled) { Text(n.toString()) }
            }
        }
        ShareHint("Третий успех восстанавливает 1 хит и сбрасывает обе шкалы.")
    }
    SheetCalculator(editor.enabled, Int.MAX_VALUE.toLong()) { amount, clear ->
        val value = amount?.toInt() ?: 0
        val afterDamage = (current - (value - temporary).coerceAtLeast(0)).coerceAtLeast(0)
        val shield = (temporary - value).coerceAtLeast(0)
        val healed = min(maximum.toLong(), current.toLong() + value).toInt()
        val added = temporary.toLong() + value
        CalculatorAction("Урон", Share.colors.danger,
            if (value > 0) "→ $afterDamage" + if (shield > 0) " +$shield" else "" else null,
            value > 0 && (current > 0 || temporary > 0)) {
            editor.checked(clear) { sheet.hpPatches(afterDamage, shield, base) }
        }
        CalculatorAction("Лечение", Share.colors.success, if (value > 0) "→ $healed" else null,
            value > 0 && current < maximum) {
            editor.checked(clear) { sheet.hpPatches(healed, temporary, base) }
        }
        CalculatorAction("Временные", Share.colors.info, if (value > 0) "→ +$added" else null,
            value > 0 && added <= 9999) {
            editor.checked(clear) { sheet.hpPatches(current, added.toInt(), base) }
        }
    }
    if (pools.isNotEmpty()) {
        HorizontalDivider(color = Share.colors.border)
        ShareHint("Доступные кости хитов")
        for (pool in pools) Row(verticalAlignment = Alignment.CenterVertically) {
            SystemDie(pool.sides, 30.dp, tint = Share.colors.success)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                ShareCounter("Из " + pool.total, pool.remaining, 0..pool.total, enabled = editor.enabled) { next ->
                    editor.set(listOf("hp", "hitDice"), sheet.withHitPoolRemaining(pool, next))
                }
            }
        }
    }
    var settings by remember { mutableStateOf(false) }
    ShareValueRow("Настройка хитов", if (settings) "Свернуть" else "Изменить",
        onClick = { settings = !settings })
    if (settings) {
        Counter("Текущие", current, 0..maximum) { editor.edit { sheet.hpPatches(it, temporary, base) } }
        Counter("Временные", temporary, 0..9999) { editor.edit { sheet.hpPatches(current, it, base) } }
        Counter("Базовый максимум", base, 0..9999) { editor.edit { sheet.hpPatches(current, temporary, it) } }
        val original = remember(hp["max"]) { ScoreDraft.read(hp["max"]) }
        if (original != null) {
            var draft by remember(original) { mutableStateOf(original) }
            StatBonusFields(draft, editor.enabled) { draft = it }
            if (draft !== original) ShareButton({
                editor.set(listOf("hp", "max"), draft.save())
            }, enabled = editor.enabled && draft.total?.let { it in 0L..9999L } == true) { Text("Сохранить бонусы") }
        }
    }
    val history = hp["history"].arrayValue().filterIsInstance<JsonObject>()
    if (history.isNotEmpty()) {
        var open by remember { mutableStateOf(false) }
        ShareTextButton({ open=!open }) { Text("История максимума · " + history.size) }
        if (open) for (entry in history.asReversed()) ShareValueRow(when(entry.text("kind")) {
            "manual" -> "Вручную"
            "untracked" -> "Начальное значение"
            else -> entry.text("title").ifBlank { "Уровень " + entry.text("level") }
        },signed(entry["gain"].number()))
    }
}
