package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

private val diePattern = Regex("""(\d*)d(\d+)""", RegexOption.IGNORE_CASE)
private val damageTag = Regex("""\{[^}]*\}""")

/** Render the engine expression, preserving the operators and any non-dice terms. */
@Composable
internal fun DiceExpression(expression: String, tint: Color = Share.colors.text) {
    val formula = expression.replace(damageTag, "")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        @Composable fun number(text: String) {
            if (text.isNotBlank()) Text(text.trim().replace("-", "−"), fontSize = 17.sp,
                lineHeight = 21.sp, color = tint, fontWeight = FontWeight.Bold)
        }
        var start = 0
        for (match in diePattern.findAll(formula)) {
            number(formula.substring(start, match.range.first))
            val count = match.groupValues[1].toIntOrNull() ?: 1
            if (count != 1) number("$count ×")
            val sides = match.groupValues[2].toIntOrNull()
            if (sides == null) number(match.value) else DieSymbol(sides, number = true)
            start = match.range.last + 1
        }
        number(formula.substring(start))
    }
}

@Composable
internal fun WeaponFormula(lines: List<FormulaSource>, tint: Color = Share.colors.text) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        lines.filter { it.expression.isNotBlank() }.forEachIndexed { index, line ->
            val formula = line.expression.substringBefore('{')
            val type = line.expression.substringAfter('{', "").substringBefore('|').substringBefore('}')
            val plus = when {
                formula.startsWith('-') || formula.startsWith('+') -> ""
                index > 0 -> "+ "
                else -> ""
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.heightIn(min = 38.dp).horizontalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center) { DiceExpression(plus + formula, tint) }
                Text(line.source, color = Share.colors.secondary, fontSize = 11.sp, lineHeight = 14.sp)
                if (type.isNotBlank()) Text(type, fontSize = 10.sp, lineHeight = 13.sp, color = tint)
            }
        }
    }
}

internal fun DndDerivedValues.attackDice(request: SheetRollRequest): List<OwnedDerivedRule> =
    rules("roll_bonus", request.ruleContext()).filter { it.rule.text("formula").isNotBlank() }

internal fun attackLines(
    attack: SheetRollRequest, sources: List<FormulaSource>, bonuses: List<OwnedDerivedRule>,
    mode: String? = null,
) = buildList {
    if (mode != null) add(FormulaSource(when (mode) {
        "advantage" -> "Преимущество"
        "disadvantage" -> "Помеха"
        else -> "Атака"
    }, if (mode == "normal") "1d20" else "2d20"))
    for (source in sources) {
        val number = source.expression.toIntOrNull()
        add(if (number == null) source else source.copy(expression = signed(number)))
    }
    val rest = attack.bonus - sources.sumOf { it.expression.toIntOrNull() ?: 0 }
    if (rest != 0 || sources.isEmpty()) add(FormulaSource("Бонус", signed(rest)))
    for (bonus in bonuses) {
        if (bonus.rule.text("key") !in attack.excludedBonuses)
            add(FormulaSource(bonus.sourceLabel, bonus.rule.text("formula")))
    }
}

@Composable
internal fun AttackBonusChoices(
    bonuses: List<OwnedDerivedRule>, excluded: List<String>, update: (List<String>) -> Unit,
) {
    if (bonuses.isEmpty()) return
    ShareMenuLabel("Дополнительные эффекты")
    for (bonus in bonuses) {
        val key = bonus.rule.text("key")
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(bonus.sourceLabel.ifBlank { "Дополнительный эффект" }, Modifier.weight(1f))
            Box(Modifier.widthIn(max = 110.dp).horizontalScroll(rememberScrollState())) {
                DiceExpression(bonus.rule.text("formula"))
            }
            ShareSwitch(key !in excluded, { update(if (it) excluded - key else excluded + key) })
        }
    }
}

@Composable
internal fun WeaponChoice(label: String, selected: Boolean, enabled: Boolean = true, change: () -> Unit) {
    val shape = MaterialTheme.shapes.medium
    Column(Modifier.width(100.dp).heightIn(min = 70.dp).clip(shape)
        .background(if (selected) Share.colors.selection else Share.colors.raised)
        .border(1.dp, if (selected) Share.colors.highlight else Share.colors.border, shape)
        .clickable(enabled = enabled, onClick = change).padding(7.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        val icon = when (label) {
            "Критическое" -> Res.drawable.lucide_zap
            "Двумя руками" -> Res.drawable.lucide_swords
            else -> Res.drawable.lucide_crosshair
        }
        Icon(painterResource(icon), null, Modifier.size(21.dp),
            tint = if (selected) Share.colors.highlight else Share.colors.muted)
        Text(label, fontSize = 12.sp, lineHeight = 15.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            color = if (enabled) Share.colors.text else Share.colors.muted)
    }
}

@Composable
internal fun AttackPreview(
    derived: DndDerivedValues, request: SheetRollRequest, sources: List<FormulaSource>, mode: String,
    changeMode: (String) -> Unit, exclude: (List<String>) -> Unit,
) {
    val (effects, labels) = rollEffects(derived, request)
    val effective = automaticRollMode(mode, effects)
    val bonuses = derived.attackDice(request)
    WeaponFormula(attackLines(request, sources, bonuses, effective), Share.colors.highlight)
    ShareMenuDivider()
    RollModeChoices(effective, false, changeMode)
    for (name in labels) ShareHint(name)
    if (request.criticalThreshold < 20) ShareHint("Критическое попадание от ${request.criticalThreshold}")
    AttackBonusChoices(bonuses, request.excludedBonuses, exclude)
    val ending = derived.sheet.values["states"].arrayValue().mapNotNull {
        derived.items[it.objectValue()["effect_id"].referenceId()]?.takeIf { item -> item.endsOnAttack() }?.name
    }.distinct()
    if (ending.isNotEmpty()) ShareHint("После атаки закончится · " + ending.joinToString())
}

@Composable
internal fun RolledDice(parts: List<JsonObject>) {
    if (parts.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        var visible = 0
        for ((index, part) in parts.withIndex()) {
            if (visible >= 8) { Text("…"); break }
            val sign = part.text("sign")
            if (index > 0 || sign == "-") Text(sign, Modifier.padding(top = 8.dp))
            if (part.text("kind") == "dice") {
                val dropped = part["dropped"].arrayValue().map { it.number() }
                for ((i, roll) in part["rolls"].arrayValue().withIndex()) {
                    if (visible++ >= 8) { Text("…"); break }
                    val discarded = i in dropped
                    val color = Share.colors.secondary
                    Box(Modifier.alpha(if (discarded) .55f else 1f).drawWithContent {
                        drawContent()
                        if (discarded) drawLine(color, androidx.compose.ui.geometry.Offset(0f, size.height),
                            androidx.compose.ui.geometry.Offset(size.width, 0f), 1.5.dp.toPx())
                    }) { DieSymbol(part["sides"].number(20), true, roll.number()) }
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
            Box(Modifier.alpha(if (rejected) .42f else 1f)) { DieSymbol(20, true, face) }
        }
        if (roll.bonus != 0) Text(signed(roll.bonus), fontWeight = FontWeight.Bold)
    }
}
