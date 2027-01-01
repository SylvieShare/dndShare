package ru.dndshare.preview.creation

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
private fun ScoreRolls(draft: CreationDraft, change: (CreationDraft) -> Unit) {
    var reroll by remember { mutableStateOf(false) }
    var sequence by remember { mutableIntStateOf(0) }
    val pool = draft.scorePool()
    fun roll() {
        sequence++
        change(draft.rollScores())
    }
    ShareSecondaryButton({ if (pool.isEmpty()) roll() else reroll = true }) {
        Text(if (pool.isEmpty()) "Бросить 4к6 × 6" else "Перебросить")
    }
    if (reroll) WizardConfirmation("Перебросить характеристики?",
        "Текущие результаты и назначения будут сброшены.", "Перебросить", { reroll = false }) {
        reroll = false
        roll()
    }
    if (pool.isEmpty()) {
        ShareHint("Шесть бросков по четыре к6. В каждом не учитывается один наименьший результат.")
        return
    }
    val motion = if (sequence == 0) null else key(sequence) { rememberRollMotion(false) }
    if (draft.rolls.isNotEmpty()) {
        val minimum = with(LocalDensity.current) { 138.dp + 22.sp.toDp() }
        ShareAdaptiveGrid(draft.rolls.indices.toList(), minimum, 3, { it }, gap = 8.dp) { index ->
            val dice = draft.rolls[index]
            val dropped = dice.indexOf(dice.min())
            val parts = remember(dice) {
                listOf(buildJsonObject {
                    put("kind", "dice")
                    put("sides", 6)
                    put("rolls", JsonArray(dice.map(::JsonPrimitive)))
                    put("dropped", JsonArray(listOf(JsonPrimitive(dropped))))
                })
            }
            val frame by remember(parts, motion) {
                derivedStateOf { rollFrame(parts, dice.keptTotal().toString(), motion?.tick ?: 560, false) }
            }
            val target = draft.assignments.entries.firstOrNull { it.value == index }?.key
            ShareTile(Modifier.fillMaxWidth(), padding = PaddingValues(6.dp), gap = 3.dp) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally)) {
                    Text(frame.total, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = Share.colors.highlight)
                    frame.parts.single()["rolls"].arrayValue().forEachIndexed { pos, value ->
                        val dimmed = frame.settled && dropped == pos
                        SystemDie(6, 28.dp, value.number(), modifier = Modifier.rollTumble(motion).alpha(if (dimmed) .28f else 1f))
                    }
                }
                Text(target ?: "Свободно", Modifier.align(Alignment.CenterHorizontally), fontSize = 12.sp, lineHeight = 16.sp,
                    color = if (target == null) Share.colors.secondary else Share.colors.highlight)
            }
        }
    }
}

@Composable
private fun ScorePicker(stat: String, draft: CreationDraft, pool: List<Int>, change: (CreationDraft) -> Unit) {
    val current = draft.assignments[stat]
    val choices = buildList {
        if (current != null) add("" to "Не назначено")
        pool.forEachIndexed { index, value ->
            val other = draft.assignments.entries.firstOrNull { it.value == index && it.key != stat }
            if (other == null || current != null) {
                val label = if (other == null) "$value" else "$value · обмен с " + other.key
                add(index.toString() to label)
            }
        }
    }
    ChooseRow("База", choices, listOfNotNull(current?.toString())) {
        change(draft.assignScore(stat, it.toIntOrNull()))
    }
}

@Composable
internal fun BackgroundBonuses(context: CreationContext, change: (CreationDraft) -> Unit) {
    val draft = context.draft
    val allowed = context.backgroundAbilityOptions()
    val values = draft.backgroundAsi
    var pattern by rememberSaveable(draft.selected["background"]) {
        mutableStateOf(BackgroundPattern.entries.firstOrNull { it.accepts(values, allowed) } ?: BackgroundPattern.Split)
    }
    val complete = pattern.accepts(values, allowed) && values.values.sum() == pattern.bonuses.sum()
    ShareSection("Прибавки к характеристикам") {
        ScrollTabs(BackgroundPattern.entries.map { it.bonuses.joinToString(" / ") { value -> signed(value) } },
            pattern.ordinal) { index ->
            pattern = BackgroundPattern.entries[index]
            change(draft.copy(backgroundAsi = emptyMap()))
        }
        ShareHint("Выберите разные характеристики. Смена схемы сбросит прибавки.")
        for (bonus in pattern.bonuses.distinct()) {
            val count = pattern.bonuses.count { it == bonus }
            Text(signed(bonus) + " · " + values.values.count { it == bonus } + " / " + count,
                color = if (complete) Share.colors.highlight else Share.colors.secondary, fontSize = 13.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((i, stat) in creationStats.withIndex()) if (stat in allowed) {
                    val next = pattern.toggle(values, stat, bonus, allowed)
                    ShareChip(values[stat] == bonus, { change(draft.copy(backgroundAsi = next)) },
                        enabled = next != values) { Text(statTitles[i] + " " + signed(bonus)) }
                }
            }
        }
        if (!pattern.accepts(values, allowed)) ShareTextButton({ change(draft.copy(backgroundAsi = emptyMap())) }) {
            Text("Сбросить недоступные прибавки")
        }
    }
}

@Composable
internal fun Attributes(context: CreationContext, change: (CreationDraft) -> Unit) {
    val draft = context.draft
    val primary = context.item("charClass")?.data?.get("primary_abilities").arrayValue()
        .mapNotNull { it.referenceId()?.toInt()?.let { id -> creationStats.getOrNull(id - 1) } }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((key, title) in listOf("array" to "Набор", "point" to "Покупка", "roll" to "Кубики")) {
            ShareChip(draft.method == key, { if (draft.method != key) change(draft.changeScoreMethod(key)) }) { Text(title) }
        }
    }
    val pool = draft.scorePool()
    val remaining = pointBuyRemaining(draft)
    when (draft.method) {
        "array" -> ShareSecondaryButton({ change(draft.quickScores(primary)) }, Modifier.fillMaxWidth()) {
            Icon(painterResource(Res.drawable.lucide_zap), null, Modifier.size(18.dp), tint = Share.colors.highlight)
            Spacer(Modifier.width(6.dp))
            Text("Быстрая сборка")
        }
        "roll" -> ScoreRolls(draft, change)
        "point" -> {
            ShareValueRow("Осталось очков", "$remaining / $pointBuyBudget", filled = true)
            ShareHint("Базовые значения от 8 до 15. Прибавки не расходуют очки.")
        }
    }
    if (pool.isNotEmpty()) {
        val unused = pool.filterIndexed { index, _ -> index !in draft.assignments.values }
        ShareHint(if (unused.isEmpty()) "Все значения распределены" else
            "Осталось распределить · " + unused.joinToString(" · "))
    }
    val allowed = context.backgroundAbilityOptions()
    if (draft.version == "2024") ShareHint("Бонусы предыстории · +2 и +1 или три раза по +1")
    val base = creationScores(draft)
    val preview = remember(context) { creationEvaluation(context) }
    ShareAdaptiveGrid(creationStats, 280.dp, 3, { it }) { stat ->
        val index = creationStats.indexOf(stat)
        val meta = context.metadata.suggests["16"]?.find { it.id == index + 1L }
        val tint = colorFromHex(meta?.color.orEmpty(), Share.colors.highlight)
        val score = base[stat]?.let { preview.statScore(stat) }
        val keyAbility = stat in primary
        val outline = if (keyAbility) Modifier.border(1.dp, Share.colors.highlight.copy(alpha = .55f), MaterialTheme.shapes.large)
            else Modifier
        ShareTile(Modifier.fillMaxWidth().then(outline), padding = PaddingValues(13.dp),
            color = if (keyAbility) Share.colors.selection else Share.colors.surface) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                if (meta?.iconImageUrl != null) Artwork(meta.iconImageUrl, statTitles[index], Modifier.size(32.dp), handbook = true, fit = true)
                else DisplayGlyph(meta?.svg.orEmpty(), statTitles[index], tint, Modifier.size(27.dp)) {
                    Text(stat, color = tint, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                Text(statTitles[index], Modifier.weight(1f), fontWeight = FontWeight.Bold)
                if (keyAbility) {
                    Icon(painterResource(Res.drawable.lucide_sparkles), null, Modifier.size(15.dp), tint = Share.colors.highlight)
                    Text("Ключевая", color = Share.colors.highlight, fontSize = 12.sp)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    ShareHint("Итог")
                    Text(score?.toString() ?: "?", fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, color = tint)
                }
                Column(horizontalAlignment = Alignment.End) {
                    ShareHint("Модификатор")
                    val modifier = score?.let(::abilityModifier)
                    val ink = when {
                        modifier == null || modifier == 0 -> Share.colors.secondary
                        modifier > 0 -> Share.colors.success
                        else -> Share.colors.danger
                    }
                    Text(modifier?.let(::signed) ?: "—", color = ink, fontSize = 20.sp, lineHeight = 24.sp,
                        fontWeight = FontWeight.Bold, modifier = Modifier.background(ink.copy(alpha = .12f), MaterialTheme.shapes.small)
                            .padding(horizontal = 10.dp, vertical = 2.dp))
                }
            }
            if (draft.method == "point") {
                val stored = base.getValue(stat)
                val value = stored.coerceIn(8,15)
                val cost = nextScoreCost(value)
                val max = if (cost != null && cost <= remaining) value + 1 else value
                if (stored != value) {
                    ShareTextButton({ change(draft.buyScore(stat,8)) }) { Text("Вернуть базу к 8") }
                } else {
                    Counter("База", value, 8..max) { change(draft.buyScore(stat, it)) }
                    ShareHint(if (cost == null) "Достигнут максимум" else "Следующий шаг · $cost очк.")
                }
            } else if (pool.isNotEmpty()) ScorePicker(stat, draft, pool, change)
            if (draft.version == "2024" && stat in allowed) Counter("Предыстория", draft.backgroundAsi[stat] ?: 0,
                0..(3 - (draft.backgroundAsi - stat).values.sum()).coerceIn(0, 2)) {
                change(draft.copy(backgroundAsi = draft.backgroundAsi + (stat to it)))
            }
            val bonuses = preview.values[stat].objectValue()["value"].objectValue()["bonuses"].arrayValue()
            for (raw in bonuses) {
                val bonus = raw.objectValue()
                if (draft.version == "2024" && bonus.text("name") == context.item("background")?.name) continue
                val label = bonus.text("name").ifBlank { bonus.text("title") }.ifBlank { "Бонус" }
                ShareHint(label + " · " + signed(bonus["value"].number()))
            }
        }
    }
}
