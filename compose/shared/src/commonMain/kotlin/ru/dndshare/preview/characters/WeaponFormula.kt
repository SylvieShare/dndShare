package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.resources.*
import ru.dndshare.preview.SystemDie
import ru.dndshare.preview.WeaponValueSize
import ru.sylvieshare.ui.*

private val diePattern = Regex("""(\d*)d(\d+)""", RegexOption.IGNORE_CASE)
private val damageTag = Regex("""\{([^|}]*)(?:\|([^}]*))?\}""")
private val expressionToken = Regex("""\d*d\d+|[+\-−*×]|[^+\-−*×]+""", RegexOption.IGNORE_CASE)

private data class DamageType(val label: String, val color: String)
private data class FormulaColumn(
    val source: String,
    val expression: String,
    val alternative: String? = null,
    val types: List<DamageType> = emptyList(),
)

@Composable
private fun FormulaOperator(symbol: String) {
    Text(symbol, fontSize = 18.sp, lineHeight = 22.sp, color = Share.colors.secondary,
        fontWeight = FontWeight.SemiBold)
}

/** Operators get their own space, including inside formulas with several dice. */
@Composable
internal fun DiceExpression(expression: String, tint: Color = Share.colors.text) {
    val formula = expression.replace(damageTag, "").replace(Regex("""\s+"""), "")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        @Composable fun number(text: String, count: Boolean = false) {
            Text(text, fontSize = if (count) 18.sp else WeaponValueSize,
                lineHeight = if (count) 22.sp else 34.sp, color = tint, fontWeight = FontWeight.Bold)
        }
        for (match in expressionToken.findAll(formula)) {
            val token = match.value
            val die = diePattern.matchEntire(token)
            val sides = die?.groupValues?.get(2)?.toIntOrNull()
            when {
                token == "+" -> FormulaOperator("+")
                token == "-" || token == "−" -> FormulaOperator("−")
                token == "*" || token == "×" -> FormulaOperator("×")
                sides != null -> {
                    val count = die.groupValues[1].toIntOrNull() ?: 1
                    if (count != 1) {
                        number(count.toString(), count = true)
                        FormulaOperator("×")
                    }
                    SystemDie(sides, 37.dp)
                }
                else -> number(token)
            }
        }
    }
}

@Composable
private fun DamageTypeLabel(label: String, tint: Color) {
    if (label.isBlank()) return
    HorizontalDivider(color = tint.copy(alpha = .65f))
    Text(label, color = tint, fontSize = 11.sp, lineHeight = 15.sp,
        fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
}

@Composable
fun WeaponFormula(lines: List<FormulaSource>, tint: Color = Share.colors.text, damageType: String = "") {
    FormulaBreakdown(lines.filter { it.expression.isNotBlank() }.map { line ->
        FormulaColumn(line.source, line.expression, types = damageTag.findAll(line.expression).map {
            DamageType(it.groupValues[1], it.groupValues[2])
        }.filter { it.label.isNotBlank() }.distinctBy { it.label }.toList())
    }, tint, damageType)
}

@Composable
internal fun WeaponDamageFormula(view: WeaponReadout) {
    val primary = view.parts.take(view.basePartCount)
    val alternate = view.twoHanded.take(view.twoHandedPartCount)
    fun column(part: WeaponDamagePart?, other: WeaponDamagePart? = null) = FormulaColumn(
        "Оружие", part?.formula ?: "0", other?.formula?.takeUnless { it == part?.formula },
        listOfNotNull(part, other).filter { it.type.isNotBlank() }.distinctBy { it.type }
            .map { DamageType(it.type, it.color) },
    )
    val columns = buildList {
        val count = if (alternate.isEmpty()) primary.size else maxOf(primary.size, alternate.size)
        repeat(count) { index ->
            val part = primary.getOrNull(index)
            val alternative = if (alternate.isEmpty()) null else alternate.getOrNull(index)
            val source = column(part, alternative)
            add(if (alternate.isNotEmpty() && alternative == null) source.copy(alternative = "0") else source)
        }
        view.parts.drop(view.basePartCount).forEach { add(column(it)) }
        view.damageSources.forEach { add(FormulaColumn(it.source, it.expression)) }
        if (isEmpty()) add(FormulaColumn("Оружие", "0"))
    }
    FormulaBreakdown(columns, Share.colors.warning)
}

@Composable
private fun FormulaBreakdown(columns: List<FormulaColumn>, fallback: Color, defaultType: String = "") {
    val types = columns.firstOrNull { it.types.isNotEmpty() }?.types
        ?: listOfNotNull(defaultType.takeIf(String::isNotBlank)?.let { DamageType(it, "") })
    val groups = columns.groupBy { it.types.ifEmpty { types } }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((groupIndex, group) in groups.entries.withIndex()) {
            val (damageTypes, terms) = group
            val tint = poolColor(damageTypes.firstOrNull()?.color.orEmpty(), fallback)
            FormulaGroup(caption = {
                for (type in damageTypes) DamageTypeLabel(type.label, poolColor(type.color, tint))
            }) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    terms.forEachIndexed { index, term ->
                        val expression = term.expression.trim()
                        val sign = when (expression.firstOrNull()) {
                            '-', '−' -> "−"
                            else -> if (groupIndex > 0 || index > 0) "+" else ""
                        }
                        val value = expression.trimStart('+', '-', '−')
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            if (sign.isNotEmpty()) Box(Modifier.height(38.dp), contentAlignment = Alignment.Center) {
                                FormulaOperator(sign)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Row(Modifier.heightIn(min = 38.dp).horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    DiceExpression(value, tint)
                                    term.alternative?.let {
                                        FormulaOperator("/")
                                        DiceExpression(it, poolColor(term.types.getOrNull(1)?.color.orEmpty(), tint))
                                    }
                                }
                                if (term.source.isNotBlank()) Text(term.source, color = Share.colors.secondary,
                                    fontSize = 11.sp, lineHeight = 14.sp, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FormulaGroup(caption: @Composable () -> Unit, formula: @Composable () -> Unit) {
    Layout(content = {
        formula()
        Column(horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)) { caption() }
    }) { (terms, label), constraints ->
        // Give the terms the real available width. FlowRow's intrinsic width
        // can omit space needed by the sign and the gaps between addends.
        val measuredTerms = terms.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val width = constraints.constrainWidth(maxOf(measuredTerms.width, label.maxIntrinsicWidth(Constraints.Infinity)))
        val measuredLabel = label.measure(Constraints.fixedWidth(width))
        val gap = if (measuredLabel.height == 0) 0 else 3.dp.roundToPx()
        layout(width, constraints.constrainHeight(measuredTerms.height + gap + measuredLabel.height)) {
            measuredTerms.placeRelative(0, 0)
            measuredLabel.placeRelative(0, measuredTerms.height + gap)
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
