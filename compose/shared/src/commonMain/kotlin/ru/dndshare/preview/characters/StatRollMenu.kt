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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

private val RollSource.isValueSource get() = mode.isEmpty() && bonusKey == null

@Composable
private fun SourceIcon(url: String?, label: String, fallback: DrawableResource, size: Dp) {
    if (!url.isNullOrBlank()) {
        Artwork(url, label, Modifier.size(size), handbook = true, fit = true)
    } else {
        Icon(painterResource(fallback), null, Modifier.size(size), tint = Share.colors.secondary)
    }
}

@Composable
private fun RollSourceIcon(source: RollSource, size: Dp) {
    val item = source.item
    val fallback = when {
        item?.typeId == 12L -> Res.drawable.lucide_shield
        source.bonusKey != null -> Res.drawable.lucide_dices
        item == null && source.adjustment != null -> Res.drawable.lucide_pencil
        else -> Res.drawable.lucide_sparkles
    }
    SourceIcon(item?.iconImageUrl?.takeIf(String::isNotBlank) ?: item?.coverImageUrl,
        item?.name ?: source.label, fallback, size)
}

@Composable
private fun StatBreakdownLine(label: String, value: String, icon: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        icon()
        Text(label, Modifier.weight(1f), color = Share.colors.secondary, fontSize = 12.sp, lineHeight = 16.sp)
        Text(value, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

@Composable
internal fun StatBreakdown(
    derived: DndDerivedValues,
    id: String,
    request: SheetRollRequest,
    sources: List<RollSource>,
    penalty: Int = 0,
    showTotal: Boolean = false,
) {
    val index = creationStats.indexOf(id)
    val ability = derived.metadata.suggests["16"]?.find { it.id == index + 1L }
    val title = ability?.value ?: statTitles[index]
    val modifier = derived.metrics.stats.getValue(id).modifier
    val training = request.proficiencyRank * derived.proficiency
    val valueSources = sources.filter(RollSource::isValueSource)
    val extra = request.bonus - modifier - training - valueSources.sumOf { it.adjustment ?: 0 }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        StatBreakdownLine("Модификатор · $title", signed(modifier)) {
            SourceIcon(ability?.iconImageUrl, title, Res.drawable.lucide_activity, 20.dp)
        }
        if (training != 0) {
            val expert = request.proficiencyRank >= 2
            StatBreakdownLine(if (expert) "Компетентность" else "Владение", signed(training)) {
                SourceIcon(null, "", if (expert) Res.drawable.lucide_gem else Res.drawable.lucide_circle_check, 20.dp)
            }
        }
        for (source in valueSources) {
            val name = source.item?.name ?: source.label
            val amount = source.adjustment
            if (amount != null) {
                StatBreakdownLine(name, signed(amount)) { RollSourceIcon(source, 20.dp) }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    RollSourceIcon(source, 20.dp)
                    Text("$name · ${source.mechanic}", Modifier.weight(1f), color = Share.colors.secondary,
                        fontSize = 12.sp, lineHeight = 16.sp)
                }
            }
        }
        if (extra != 0) StatBreakdownLine("Прочие поправки", signed(extra)) {
            SourceIcon(null, "", Res.drawable.lucide_sparkles, 20.dp)
        }
        if (penalty > 0) StatBreakdownLine("Истощение", signed(-penalty)) {
            SourceIcon(null, "", Res.drawable.lucide_activity, 20.dp)
        }
        if (showTotal) {
            ShareMenuDivider()
            StatBreakdownLine("Итого", signed(request.bonus - penalty)) {
                Spacer(Modifier.size(20.dp))
            }
        }
    }
}

@Composable
internal fun StatDie(tint: Color, size: Dp, numbered: Boolean = false) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        DieFace(tint, Modifier.fillMaxSize())
        if (numbered) {
            // SystemDie.vue uses a 56-unit viewBox, 20-unit type and a 3-unit outline.
            val density = LocalDensity.current
            val font = with(density) { (size * (20f / 56f)).toSp() }
            val stroke = with(density) { (size * (3f / 56f)).toPx() }
            val style = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace,
                fontSize = font, lineHeight = font, fontWeight = FontWeight.Bold)
            Text("20", color = Color(0xff0a0b12), style = style.copy(drawStyle = Stroke(stroke)))
            Text("20", color = Color.White, style = style)
        }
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
    derived: DndDerivedValues, offer: Offer, effective: String,
    busy: Boolean, canRoll: Boolean, edit: (() -> Unit)?, changeMode: (String) -> Unit,
    close: () -> Unit, inSession: Boolean, extra: @Composable () -> Unit,
    roll: (SheetRollRequest) -> Unit,
) {
    val target = requireNotNull(offer.stat)
    val request = offer.request
    val index = creationStats.indexOf(target.id)
    val meta = derived.metadata.suggests["16"]?.find { it.id == index + 1L }
    val tint = meta?.color?.removePrefix("#")?.takeIf { it.length == 6 }?.toIntOrNull(16)
        ?.let { Color(it or 0xff000000.toInt()) } ?: statPalette[index]
    val title = if (target.skill != null) request.title else
        (meta?.value ?: statTitles[index]) + if (target.save) " — спасбросок" else " — проверка"
    val sources = remember(derived, request, target.id, target.skill) {
        derived.statSources(request, target.id, target.skill)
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
        sources.filter { it.bonusKey != null && it.bonusKey !in excluded }.forEach { add("+ " + it.formula) }
    }.joinToString(" ")
    ShareActionMenu(close, anchor = ShareMenuAnchor.Pointer, target = target.bounds, width = 342.dp) {
        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            StatDie(tint, 46.dp, numbered = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold)
                    Text(signed(flat), Modifier.padding(start = 4.dp), fontWeight = FontWeight.Bold)
                }
            }
            if (edit != null) {
                VerticalDivider(Modifier.height(46.dp), color = Share.colors.outline)
                Column(Modifier.clip(MaterialTheme.shapes.small).background(Share.colors.raised).clickable(enabled = !busy, onClick = shareMenuExitAction(edit))
                    .padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(painterResource(Res.drawable.lucide_pencil), null, Modifier.size(24.dp), tint = Share.colors.warning)
                    Text("Изменить", fontSize = 11.sp)
                }
            }
        }
        Box(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 7.dp)) {
            StatBreakdown(derived, target.id, request, sources, penalty = penalty)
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
            val rollSources = sources.filterNot(RollSource::isValueSource)
            if (rollSources.isNotEmpty()) Spacer(Modifier.height(4.dp))
            for (source in rollSources) {
                val key = source.bonusKey
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                    val item = source.item
                    val name = item?.name ?: source.label
                    RollSourceIcon(source, 34.dp)
                    Column(Modifier.weight(1f)) {
                        Text(name, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
                        Text(source.mechanic, fontSize = 12.sp, lineHeight = 16.sp, color = when (source.mode) {
                            "advantage" -> Share.colors.success
                            "disadvantage" -> Share.colors.danger
                            else -> Share.colors.secondary
                        })
                    }
                    if (key != null) ShareSwitch(key !in excluded, {
                        excluded = if (key in excluded) excluded - key else excluded + key
                    })
                }
            }
            extra()
        }
        ShareMenuDivider()
        ShareActionItem(if (inSession) "Бросить в сессии" else "Бросить",
            enabled = canRoll && !busy, icon = { Icon(painterResource(Res.drawable.lucide_dices), null) }, trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatDie(tint, 34.dp, numbered = true)
                    Text(formula.removePrefix("1d20"), Modifier.widthIn(max = 94.dp), fontSize = 14.sp, color = tint)
                }
            }, onClick = shareMenuExitAction { roll(chosen) })
    }
}
