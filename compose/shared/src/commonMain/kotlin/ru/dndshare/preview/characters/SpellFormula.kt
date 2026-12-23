package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.FormulaOperator
import ru.sylvieshare.ui.*

internal fun CharacterSheet.highestSpellSlot(): Int = values["spells"].objectValue()["slot_pools"].objectValue()
    .values.flatMap { it.arrayValue() }.map { it.objectValue() }
    .filter { it["total"].number() > 0 }.maxOfOrNull { it["level"].number() } ?: 0

@Composable
internal fun SpellFormula(
    terms: List<SheetDamageTerm>, spell: SpellReadout, option: SpellRuleOption, circle: Int,
    maxCircle: Int, metadata: HandbookMetadata, damageType: Long? = null, hideType: Boolean = false,
) {
    val rule = option.rule
    val base = spell.item.data["lvl"].number()
    val scale = remember(rule) { spellScaling(rule) }
    val applied = scale?.steps(base, circle, spell.characterLevel) ?: 0
    val instances = spellInstances(rule, base, circle, spell.characterLevel)
    val healing = option.kind == "heal"
    val color = when {
        rule.text("kind") == "temporary_hp" -> Share.colors.info
        healing -> Share.colors.success
        else -> Share.colors.warning
    }
    val dieTint = if (healing) color else Color.Unspecified
    val showGrowth = scale != null && spell.reference["slotless"] != JsonPrimitive(true) &&
        (scale.byCharacterLevel || maxCircle > base && (scale.levels.isNotEmpty() || scale.limit != 0))
    val addon = remember(option, metadata, damageType, showGrowth) {
        if (showGrowth) spellScalingTerms(option, metadata, damageType) else emptyList()
    }
    val extraInstances = rule["addon_instances"].number()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            WeaponFormula(terms.map { FormulaSource("", if (hideType) it.expression else it.typedExpression()) },
                color, modifier = Modifier, defaultDieTint = dieTint)
            if (showGrowth && (addon.isNotEmpty() || extraInstances > 0)) {
                Column(Modifier.widthIn(max = 126.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val stroke = Share.colors.muted
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (applied == 0 && addon.isNotEmpty()) FormulaOperator("+", compact = true)
                        Column(Modifier.drawBehind {
                            val width = 1.dp.toPx()
                            val dash = 3.dp.toPx()
                            drawRoundRect(stroke, topLeft = Offset(width / 2, width / 2),
                                size = Size(size.width - width, size.height - width),
                                cornerRadius = CornerRadius(8.dp.toPx()),
                                style = Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash))))
                        }.padding(horizontal = 7.dp, vertical = 5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            if (addon.isNotEmpty()) {
                                WeaponFormula(addon.map { FormulaSource("", if (hideType) it.expression else it.typedExpression()) },
                                    color, modifier = Modifier, compact = true, defaultDieTint = dieTint)
                            }
                            if (extraInstances > 0) Text("+$extraInstances " + projectileLabel(extraInstances), color = color,
                                fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    val caption = scalingCaption(scale, base)
                    Text(if (applied > 0) "$caption · учтено: $applied" else caption,
                        fontSize = 10.sp, lineHeight = 13.sp, color = Share.colors.secondary, textAlign = TextAlign.Center)
                }
            }
        }
        if (instances > 1) ShareHint("Формула на один снаряд или луч · всего $instances")
    }
}

private fun scalingCaption(scale: SpellScaling, base: Int): String {
    val levels = scale.levels.sorted().joinToString(", ")
    if (scale.byCharacterLevel) return "на уровнях героя $levels"
    if (scale.levels.isNotEmpty()) return "на кругах ячейки $levels"
    val step = if (scale.slotStep == 1) "за круг" else
        "за каждые ${scale.slotStep} " + if (scale.slotStep % 10 in 2..4 && scale.slotStep % 100 !in 12..14) "круга" else "кругов"
    val limit = scale.limit?.let { " · максимум $it" }.orEmpty()
    return "$step свыше $base-го$limit"
}

private fun projectileLabel(n: Int): String = when {
    n % 100 in 11..14 -> "снарядов/лучей"
    n % 10 == 1 -> "снаряд/луч"
    n % 10 in 2..4 -> "снаряда/луча"
    else -> "снарядов/лучей"
}
