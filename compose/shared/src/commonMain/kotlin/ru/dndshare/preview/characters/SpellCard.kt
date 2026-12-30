package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun SpellCard(page: SpellPage, item: CatalogueItem?, id: Long, readout: SpellReadout?,
    prepared: Boolean, held: JsonObject?, open: (String) -> Unit) {
    val info = remember(item) { item?.let { spellPresentation(it.data) } }
    ShareTile(Modifier.fillMaxWidth().heightIn(min = SpellCardMinHeight), onClick = { open("show") },
        padding = PaddingValues(12.dp), gap = 7.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (item?.iconImageUrl.isNullOrBlank()) {
                Box(Modifier.size(40.dp).background(Share.colors.raised, androidx.compose.foundation.shape.CircleShape),
                    contentAlignment = Alignment.Center) {
                    Icon(painterResource(Res.drawable.lucide_wand_sparkles), null, Modifier.size(21.dp), tint = Share.colors.muted)
                }
            } else Artwork(item.iconImageUrl, item.name, Modifier.size(40.dp), handbook = true, fit = true)
            Column(Modifier.weight(1f)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Display(item?.name ?: "Заклинание №$id", 21f)
                    if (prepared) Text("[Подготовлено]", fontSize = 12.sp, color = Share.colors.highlight)
                }
                item?.nameEn?.takeIf { it.isNotBlank() }?.let {
                    Text(it, color = Share.colors.muted, fontSize = 11.sp, lineHeight = 15.sp)
                }
                if (readout?.reference?.get("source") is JsonObject) {
                    val combat = LocalCombat.current
                    combat.grant(readout.reference.text("key"))?.let { grant ->
                        val charge = combat.charge(grant)
                        val label = combat.sourceLabel(grant)
                        val balance = charge?.let(combat::chargeLabel)
                        val detail = listOfNotNull(label.takeIf(String::isNotBlank),balance).joinToString(" · ")
                        if (detail.isNotEmpty()) Text(detail, color = if (charge?.available == false) Share.colors.warning
                            else Share.colors.highlight, fontSize = 12.sp, lineHeight = 16.sp)
                    }
                }
            }
        }
        if (info != null) {
            if (info.parameters.isNotEmpty() || info.traits.isNotEmpty()) SpellMetadata(info)
        }
        if (readout != null) SpellMetrics(page, readout, held, open)
    }
}

@Composable
internal fun spellRollTint(rule: JsonObject, metadata: HandbookMetadata): Color {
    val firstType = rule["dices"].arrayValue().firstNotNullOfOrNull { it.objectValue()["type"].referenceId() }
        ?: rule["type_choices"].arrayValue().firstNotNullOfOrNull { it.referenceId() }
    val type = metadata.suggests["12"].orEmpty().find { it.id == firstType }
    return colorFromHex(type?.color.orEmpty(), Share.colors.secondary)
}

@Composable
private fun SpellMetrics(page: SpellPage, spell: SpellReadout, held: JsonObject?, open: (String) -> Unit) {
    val item = spell.item
    val damage = item.data["damage"].objectValue()
    val base = item.data["lvl"].number()
    val circle = spell.reference["cast_level"].number(base).coerceAtLeast(base)
    val maxCircle = remember(page.sheet) { page.sheet.highestSpellSlot() }
    val notices = spellSaveNotices(spell, held)
    if (damage["range_attack"] == JsonPrimitive(true))
        Metric("Атака", Res.drawable.roll_attack, { open("attack") }, Share.colors.highlight) {
            Text(signed(spell.attack), color = Share.colors.highlight, fontSize = WeaponValueSize, fontWeight = FontWeight.Bold)
        }
    val primarySave = spellSavingThrow(damage, spell)
    if (primarySave != null && damage["save_manual"] != JsonPrimitive(true) && damage["dices"].arrayValue().isNotEmpty()) {
        val ability = spellAbilityNames.getOrNull(primarySave["ability"].number()).orEmpty()
        val half = if (primarySave.text("onSuccess") == "half") " · ½" else ""
        ShareHint("Спасбросок · $ability · СЛ " + primarySave["dc"].number() + half)
    }
    for (notice in notices) Metric("Спас", Res.drawable.lucide_shield, { open("show") }) {
        Text("СЛ " + notice.dc + " · " + spellAbilityNames.getOrNull(notice.ability).orEmpty(),
            fontWeight = FontWeight.Bold, color = Share.colors.info)
    }
    for (option in spellRuleOptions(item)) {
        if (option.kind == "save") continue
        val healing = option.kind == "heal"
        val choices = option.rule["type_choices"].arrayValue().mapNotNull { it.referenceId() }.distinct()
        val terms = remember(spell, option, circle, page.derived.metadata) {
            runCatching { spellRollTerms(spell, option, SpellRollOptions(kind = option.kind,
                optionKey = option.key, castLevel = circle, damageType = choices.firstOrNull()), page.derived.metadata) }.getOrNull()
        }
        if (terms.isNullOrEmpty()) continue
        val icon = when {
            healing && option.rule.text("kind") == "temporary_hp" -> Res.drawable.lucide_shield_plus
            healing -> Res.drawable.lucide_heart_plus
            option.kind == "damage" -> Res.drawable.roll_damage
            else -> Res.drawable.lucide_sparkles
        }
        val damageTint = if (option.kind == "damage") spellRollTint(option.rule, page.derived.metadata) else null
        Metric(when {
            healing && option.rule.text("kind") == "temporary_hp" -> "Врем. ХП"
            healing -> "Лечение"
            option.kind == "damage" -> "Урон"
            else -> "Эффект"
        }, icon, { open(option.key) }, damageTint) {
            if (option.key.startsWith("effect:")) ShareHint(option.label)
            SpellFormula(terms, spell, option, circle, maxCircle, page.derived.metadata,
                damageType = choices.singleOrNull(), hideType = choices.size > 1)
            if (choices.size > 1) ShareHint("Тип урона на выбор")
        }
    }
}

@Composable
private fun Metric(
    label: String, icon: DrawableResource, open: () -> Unit, rollTint: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(Share.colors.raised).clickable(onClick = open)
        .heightIn(min = SpellMetricHeight).padding(8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Column(Modifier.width(48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (rollTint != null) RollArt(icon, rollTint, Modifier.size(28.dp))
            else Icon(painterResource(icon), null, Modifier.size(22.dp), tint = Share.colors.muted)
            Text(label, fontSize = 10.sp, lineHeight = 13.sp, color = Share.colors.secondary)
        }
        VerticalDivider(Modifier.height(42.dp), color = Share.colors.outline)
        Column(Modifier.weight(1f), content = content)
    }
}

@Composable
private fun SpellMetadata(info: SpellPresentation) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (info.range.isNotBlank() || info.duration.isNotBlank() || info.traits.isNotEmpty())
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    @Composable fun Tag(text: String, icon: DrawableResource? = null) {
                        if (text.isBlank()) return
                        Row(Modifier.background(Share.colors.background.copy(alpha = .55f), MaterialTheme.shapes.extraSmall)
                            .padding(horizontal = 6.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (icon != null) Icon(painterResource(icon), null, Modifier.size(14.dp), tint = Share.colors.secondary)
                            Text(text, fontSize = 12.sp, lineHeight = 15.sp,
                                color = if (icon == null) Share.colors.highlight else Share.colors.secondary,
                                fontWeight = if (icon == null) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                    Tag(info.range, Res.drawable.lucide_crosshair)
                    Tag(info.duration, Res.drawable.lucide_hourglass)
                    for (trait in info.traits) Tag(trait)
                }
            if (info.time.isNotBlank()) {
                val (icon, tint) = actionTiming(when (info.time) {
                    "Действие" -> "action"
                    "Бонусное действие" -> "bonus_action"
                    "Реакция" -> "reaction"
                    else -> "timed"
                })
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(painterResource(icon), null, Modifier.size(14.dp), tint = tint)
                    Text(info.time.uppercase(), color = tint, fontWeight = FontWeight.Bold, fontSize = 11.sp, lineHeight = 14.sp)
                }
            }
        }
        if (info.components.isNotEmpty()) Components(info)
    }
}

@Composable
private fun Components(info: SpellPresentation) {
    var open by remember { mutableStateOf(false) }
    val parts = listOf(
        Triple("В", "Вербальный", Res.drawable.lucide_audio_lines),
        Triple("С", "Соматический", Res.drawable.lucide_hand),
        Triple("М", "Материальный", Res.drawable.lucide_gem),
    ).filter { it.first in info.components }
    Row(Modifier.clip(MaterialTheme.shapes.small).clickable { open = true }
        .heightIn(min = 44.dp).padding(vertical = 5.dp).background(Color.Black.copy(alpha = .26f),
            MaterialTheme.shapes.small).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        for ((letter, label, icon) in parts) {
            Icon(painterResource(icon), label, Modifier.size(14.dp), tint = Share.colors.secondary)
            Text(letter, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
    if (open) ShareActionMenu({ open = false }, anchor = ShareMenuAnchor.Pointer, width = 300.dp) {
        ShareMenuLabel("Компоненты заклинания")
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((letter, label, _) in parts) Text("$letter · $label")
            if (info.material.isNotBlank()) RichDescription(info.material)
        }
    }
}
