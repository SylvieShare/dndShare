package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun StatBreakdown(derived: DndDerivedValues, id: String, request: SheetRollRequest, total: Boolean = false) {
    val index = creationStats.indexOf(id)
    val title = derived.metadata.suggests["16"]?.find { it.id == index + 1L }?.value ?: statTitles[index]
    val modifier = derived.metrics.stats.getValue(id).modifier
    val training = request.proficiencyRank * derived.proficiency
    val extra = request.bonus - modifier - training
    @Composable fun line(label: String, amount: Int) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), color = Share.colors.secondary, fontSize = 12.sp, lineHeight = 16.sp)
            Text(signed(amount), Modifier.padding(start = 4.dp), fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
    line("Модификатор · $title", modifier)
    if (training != 0) line(if (request.proficiencyRank == 2) "Компетентность" else "Владение", training)
    if (extra != 0) line("Дополнительные бонусы", extra)
    if (total) {
        ShareMenuDivider()
        line("Итого", request.bonus)
    }
}

@Composable
internal fun StatDie(tint: Color, modifier: Modifier, numbered: Boolean = false) {
    Box(modifier, contentAlignment = Alignment.Center) {
        DieFace(tint, Modifier.fillMaxSize())
        if (numbered) Text("20", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp,
            style = LocalTextStyle.current.copy(shadow = androidx.compose.ui.graphics.Shadow(Color.Black, blurRadius = 4f)))
    }
}

@Composable
private fun DieFace(tint: Color, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * .5f, h * .07f)
            lineTo(w * .87f, h * .285f)
            lineTo(w * .87f, h * .715f)
            lineTo(w * .5f, h * .93f)
            lineTo(w * .13f, h * .715f)
            lineTo(w * .13f, h * .285f)
            close()
        }
        drawPath(path, tint.copy(alpha = .2f))
        drawPath(path, tint, style = Stroke(1.3.dp.toPx()))
        inset(2.dp.toPx()) {
            val ratio = size.width / w
            scale(ratio, ratio, Offset.Zero) { drawPath(path, tint) }
        }
        drawCircle(Color.White.copy(alpha = .32f), w * .045f, Offset(w * .35f, h * .72f))
        drawCircle(Color.White.copy(alpha = .24f), w * .03f, Offset(w * .60f, h * .80f))
    }
}

@Composable
internal fun StatRollMenu(
    derived: DndDerivedValues, offer: Offer, effective: String, labels: List<String>,
    busy: Boolean, canRoll: Boolean, edit: (() -> Unit)?, changeMode: (String) -> Unit,
    close: () -> Unit, sessionName: String?, extra: @Composable () -> Unit,
    roll: (SheetRollRequest, Boolean) -> Unit,
) {
    val target = requireNotNull(offer.stat)
    val request = offer.request
    val index = creationStats.indexOf(target.id)
    val meta = derived.metadata.suggests["16"]?.find { it.id == index + 1L }
    val tint = meta?.color?.removePrefix("#")?.takeIf { it.length == 6 }?.toIntOrNull(16)
        ?.let { Color(it or 0xff000000.toInt()) } ?: statPalette[index]
    val title = if (target.skill != null) request.title else
        (meta?.value ?: statTitles[index]) + if (target.save) " — спасбросок" else " — проверка"
    val scope = if (target.save) "saving_throw" else "ability_check"
    val bonuses = remember(derived, request) {
        derived.rules("roll_bonus", request.ruleContext().copy(kind = scope))
            .filter { it.rule.text("formula").isNotBlank() }
    }
    var excluded by remember(offer) { mutableStateOf(request.excludedBonuses) }
    val chosen = request.copy(excludedBonuses = excluded)
    val penalty = if (derived.sheet.sourceVersion == "2024")
        2 * derived.sheet.values["exhaustion"].objectValue()["level"].number() else 0
    val flat = request.bonus - penalty
    val formula = buildList {
        add(when (effective) {
            "advantage" -> "2d20↑"
            "disadvantage" -> "2d20↓"
            else -> "1d20"
        })
        if (flat != 0) add(signed(flat))
        bonuses.filter { it.rule.text("key") !in excluded }.forEach { add("+ " + it.rule.text("formula")) }
    }.joinToString(" ")
    ShareActionMenu(close, anchor = ShareMenuAnchor.Pointer, target = target.bounds, width = 342.dp) {
        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            StatDie(tint, Modifier.size(46.dp), numbered = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold)
                    Text(signed(flat), Modifier.padding(start = 4.dp), fontWeight = FontWeight.Bold)
                }
                StatBreakdown(derived, target.id, request)
                if (penalty > 0) ShareHint("Истощение · −$penalty")
            }
            if (edit != null) {
                VerticalDivider(Modifier.height(46.dp), color = Share.colors.outline)
                Column(Modifier.clip(MaterialTheme.shapes.small).background(Share.colors.raised).clickable(enabled = !busy, onClick = edit)
                    .padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(painterResource(Res.drawable.lucide_pencil), null, Modifier.size(24.dp), tint = Share.colors.warning)
                    Text("Изменить", fontSize = 11.sp)
                }
            }
        }
        ShareMenuDivider()
        ShareMenuLabel("Режим броска")
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((mode, caption) in listOf("disadvantage" to "Помеха", "advantage" to "Преимущество")) {
                val selected = mode == effective
                val accent = if (mode == "advantage") Share.colors.success else Share.colors.danger
                val shape = MaterialTheme.shapes.medium
                Row(Modifier.weight(1f).heightIn(min = 48.dp).clip(shape)
                    .background(if (selected) accent.copy(alpha = .14f) else Share.colors.header)
                    .border(1.dp, if (selected) accent else Share.colors.outline, shape)
                    .selectable(selected, enabled = !busy, role = Role.Checkbox) {
                        changeMode(if (selected) "normal" else mode)
                    }.padding(4.dp), horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically) {
                    val marker = if (mode == "advantage") Res.drawable.roll_mode_advantage
                        else Res.drawable.roll_mode_disadvantage
                    Image(painterResource(marker), null, Modifier.size(26.dp))
                    Text(" $caption", fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (label in labels) ShareHint(label)
            if (labels.isNotEmpty()) ShareTextButton({ changeMode("auto") }, enabled = !busy) { Text("По эффектам") }
            for (bonus in bonuses) {
                val key = bonus.rule.text("key")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(bonus.sourceLabel + " · " + bonus.rule.text("formula"), Modifier.weight(1f))
                    ShareSwitch(key !in excluded, {
                        excluded = if (key in excluded) excluded - key else excluded + key
                    })
                }
            }
            extra()
            if (sessionName != null) ShareHint("В хронику · $sessionName", Modifier.padding(vertical = 5.dp))
        }
        ShareMenuDivider()
        ShareActionItem(if (sessionName == null) "Бросить" else "Бросить в сессии",
            enabled = canRoll && !busy, icon = { Icon(painterResource(Res.drawable.lucide_dices), null) }, trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatDie(tint, Modifier.size(34.dp), numbered = true)
                    Text(formula.removePrefix("1d20"), Modifier.widthIn(max = 94.dp), fontSize = 14.sp, color = tint)
                }
            }) { roll(chosen, false) }
        if (sessionName != null) ShareActionItem("Бросить только на устройстве", enabled = !busy) { roll(chosen, true) }
    }
}
