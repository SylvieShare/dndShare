package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import kotlin.math.ceil
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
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
import ru.dndshare.preview.DiceExpression
import ru.dndshare.preview.FormulaOperator
import ru.dndshare.preview.LocalRollPress
import ru.dndshare.preview.colorFromHex
import ru.dndshare.preview.formulaDamageTag
import ru.sylvieshare.ui.*

internal val LocalWeaponBaseWidth = staticCompositionLocalOf<Dp?> { null }

internal data class WeaponAlignment(val attack: List<FormulaSource>, val firstWidth: Dp)

// A single base die or a pair of grip variants can share a slot with proficiency.
// Additional damage groups retain their own order, captions and scaling.
internal fun WeaponReadout.gridBaseWidth(): Dp? {
    val part = parts.singleOrNull() ?: return null
    if (part.count != 1 || twoHanded.size > 1 || twoHanded.any { it.count != 1 }) return null
    return if (twoHanded.isNotEmpty() && twoHanded.first() != part) 108.dp else 68.dp
}

internal fun alignWeaponSources(
    attack: List<FormulaSource>, bonuses: List<FormulaSource>, width: Dp?,
): WeaponAlignment? {
    if (width == null || bonuses.isEmpty() || attack.size != bonuses.size + 1) return null
    val first = attack.singleOrNull { hit -> bonuses.none { it.source == hit.source } } ?: return null
    if (first.expression.toIntOrNull() == null) return null
    val shared = attack - first
    for ((hit, damage) in shared.zip(bonuses)) {
        val value = hit.expression.toIntOrNull() ?: return null
        if (hit.source != damage.source || value != damage.expression.toIntOrNull()) return null
    }
    return WeaponAlignment(listOf(first) + shared, width)
}

private data class DamageType(val label: String, val color: String)
private data class FormulaColumn(
    val source: String,
    val expression: String,
    val alternative: String? = null,
    val types: List<DamageType> = emptyList(),
)

@Composable
private fun DamageTypeLabel(label: String, tint: Color) {
    if (label.isBlank()) return
    HorizontalDivider(color = tint.copy(alpha = .65f))
    Text(label, color = tint, fontSize = 11.sp, lineHeight = 15.sp,
        fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
}

@Composable
fun WeaponFormula(
    lines: List<FormulaSource>, tint: Color = Share.colors.text, damageType: String = "", damageColor: String = "",
    modifier: Modifier = Modifier.fillMaxWidth(), compact: Boolean = false,
    defaultDieTint: Color = Color.Unspecified, fit: Boolean = true,
) {
    FormulaBreakdown(lines.filter { it.expression.isNotBlank() }.map { line ->
        FormulaColumn(line.source, line.expression, types = formulaDamageTag.findAll(line.expression).map {
            DamageType(it.groupValues[1], it.groupValues[2])
        }.filter { it.label.isNotBlank() }.distinctBy { it.label }.toList())
    }, tint, damageType, damageColor, modifier, compact, defaultDieTint, fit)
}

@Composable
internal fun WeaponDamageFormula(view: WeaponReadout) {
    val primary = view.parts.take(view.basePartCount)
    val alternate = view.twoHanded.take(view.twoHandedPartCount)
    fun WeaponDamagePart.typed() = SheetDamageTerm(formula, type, color).typedExpression()
    fun column(part: WeaponDamagePart?, other: WeaponDamagePart? = null) = FormulaColumn(
        "Оружие", part?.typed() ?: "0", other?.typed()?.takeUnless { it == part?.typed() },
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
private fun FormulaBreakdown(
    columns: List<FormulaColumn>, fallback: Color, defaultType: String = "", defaultColor: String = "",
    modifier: Modifier = Modifier.fillMaxWidth(), compact: Boolean = false,
    defaultDieTint: Color = Color.Unspecified, fit: Boolean = true,
) {
    val openLine = LocalRollPress.current != null
    val baseWidth = LocalWeaponBaseWidth.current
    val termHeight = when {
        compact -> 24.dp
        openLine -> 42.dp
        else -> 38.dp
    }
    val types = columns.firstOrNull { it.types.isNotEmpty() }?.types
        ?: listOfNotNull(defaultType.takeIf(String::isNotBlank)?.let { DamageType(it, defaultColor) })
    val groups = columns.groupBy { it.types.ifEmpty { types } }
    FormulaLine(modifier, if (compact) 5.dp else 10.dp, 8.dp, fit) {
        for ((groupIndex, group) in groups.entries.withIndex()) {
            val (damageTypes, terms) = group
            val typeTint = colorFromHex(damageTypes.firstOrNull()?.color.orEmpty(), Color.Unspecified)
            val tint = if (typeTint == Color.Unspecified) fallback else typeTint
            val dieTint = if (typeTint == Color.Unspecified) defaultDieTint else typeTint
            FormulaGroup(caption = {
                for (type in damageTypes) DamageTypeLabel(type.label, colorFromHex(type.color, tint))
            }) {
                FormulaLine(horizontalGap = 9.dp, verticalGap = 4.dp, fit = false) {
                    terms.forEachIndexed { index, term ->
                        val expression = term.expression.trim()
                        val sign = when (expression.firstOrNull()) {
                            '-', '−' -> "−"
                            else -> if (groupIndex > 0 || index > 0) "+" else ""
                        }
                        val value = expression.trimStart('+', '-', '−')
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            if (sign.isNotEmpty()) Box(Modifier.height(termHeight), contentAlignment = Alignment.Center) {
                                FormulaOperator(sign, compact)
                            }
                            val cell = if (index == 0 && groupIndex == 0 && baseWidth != null)
                                Modifier.widthIn(min = baseWidth) else Modifier
                            Column(cell, horizontalAlignment = Alignment.CenterHorizontally) {
                                Row(Modifier.heightIn(min = termHeight).horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    DiceExpression(value, tint, dieTint, compact)
                                    term.alternative?.let {
                                        FormulaOperator("/", compact)
                                        DiceExpression(it, tint, dieTint, compact)
                                    }
                                }
                                if (term.source.isNotBlank()) Text(term.source, Modifier.widthIn(max = 106.dp),
                                    color = if (openLine) Share.colors.secondary else Share.colors.text.copy(alpha = .88f),
                                    fontSize = 12.sp, lineHeight = 15.sp, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Measure at most twice the viewport. Wrapped inner groups report that full width,
 * so only the outer line scales the dice, operators and captions together. */
@Composable
internal fun FormulaLine(
    modifier: Modifier = Modifier,
    horizontalGap: Dp = 8.dp,
    verticalGap: Dp = 5.dp,
    fit: Boolean = true,
    content: @Composable () -> Unit,
) {
    Layout(content = content, modifier = modifier) { children, constraints ->
        val available = constraints.maxWidth
        val limit = if (fit && constraints.hasBoundedWidth) available * 2 else available
        val cell = Constraints(maxWidth = limit)
        val places = children.map { it.measure(cell) }
        val gap = horizontalGap.roundToPx()
        val natural = places.sumOf { it.width } + (places.size - 1).coerceAtLeast(0) * gap
        val width = minOf(natural, limit)
        val scale = if (fit && width > available) available.toFloat() / width else 1f
        var x = 0
        var y = 0
        var height = 0
        val offsets = places.map { item ->
            if (x > 0 && x + item.width > limit) {
                x = 0
                y += height + verticalGap.roundToPx()
                height = 0
            }
            val position = androidx.compose.ui.unit.IntOffset(x, y)
            x += item.width + gap
            height = maxOf(height, item.height)
            position
        }
        layout(constraints.constrainWidth(width), constraints.constrainHeight(ceil((y + height) * scale).toInt())) {
            places.forEachIndexed { index, item ->
                val position = offsets[index]
                if (scale == 1f) item.placeRelative(position)
                else item.placeWithLayer((position.x * scale).toInt(), (position.y * scale).toInt()) {
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = scale
                    scaleY = scale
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
            measuredTerms.placeRelative((width - measuredTerms.width) / 2, 0)
            measuredLabel.placeRelative(0, measuredTerms.height + gap)
        }
    }
}

internal fun SheetDamageTerm.typedExpression() = if (label.isBlank()) expression else "$expression{$label|$color}"

internal fun List<SheetDamageTerm>.typedFormula() = joinToString("+") { it.typedExpression() }.replace("+-", "-")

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
internal fun AttackPreview(
    derived: DndDerivedValues, request: SheetRollRequest, sources: List<FormulaSource>, mode: String,
    changeMode: (String) -> Unit, exclude: (List<String>) -> Unit,
    options: @Composable FlowRowScope.() -> Unit = {},
) {
    val (effects, labels) = rollEffects(derived, request)
    val effective = automaticRollMode(mode, effects)
    val bonuses = derived.attackDice(request)
    WeaponFormula(attackLines(request, sources, bonuses, effective), Share.colors.highlight)
    ShareMenuDivider()
    RollOptionRow {
        for ((key, label) in listOf("disadvantage" to "Помеха", "advantage" to "Преимущество")) {
            val selected = key == effective
            val color = if (key == "advantage") Share.colors.success else Share.colors.danger
            RollOption(label, selected, icon = {
                SystemDie(20, 23.dp, tint = color, mode = key)
            }) { changeMode(if (selected) "normal" else key) }
        }
        options()
        for (bonus in bonuses) {
            val key = bonus.rule.text("key")
            val selected = key !in request.excludedBonuses
            val label = bonus.sourceLabel.ifBlank { "Дополнительный эффект" }
            RollOption(label, selected, Res.drawable.lucide_sparkles, image = bonus.sourceItem?.iconImageUrl) {
                exclude(if (selected) request.excludedBonuses + key else request.excludedBonuses - key)
            }
        }
    }
    for (name in labels) ShareHint(name)
    if (request.criticalThreshold < 20) ShareHint("Критическое попадание от ${request.criticalThreshold}")
    val ending = derived.sheet.values["states"].arrayValue().mapNotNull {
        derived.items[it.objectValue()["effect_id"].referenceId()]?.takeIf { item -> item.endsOnAttack() }?.name
    }.distinct()
    if (ending.isNotEmpty()) ShareHint("После атаки закончится · " + ending.joinToString())
}
