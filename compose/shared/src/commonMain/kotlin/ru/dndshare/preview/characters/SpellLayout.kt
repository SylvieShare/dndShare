package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun SpellNotice(text: String, warning: Boolean = false) {
    val color = if (warning) Share.colors.danger else Share.colors.info
    val shape = MaterialTheme.shapes.large
    Row(Modifier.fillMaxWidth().clip(shape).background(Share.colors.surface)
        .background(color.copy(alpha = .045f)).border(1.dp, color.copy(alpha = .35f), shape).padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(if (warning) Res.drawable.lucide_circle_off else Res.drawable.lucide_book_open),
            null, Modifier.size(24.dp), tint = color)
        Text(text, fontSize = 13.sp, lineHeight = 19.sp, color = Share.colors.secondary)
    }
}

@Composable
internal fun SpellPools(page: SpellPage, pools: JsonObject, edit: () -> Unit) {
    val editor = page.editor
    val active = pools.filterValues { rows -> rows.arrayValue().any { it.objectValue()["total"].number() > 0 } }
    ShareTile(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 12.dp, vertical = 6.dp), gap = 0.dp) {
        Row(Modifier.heightIn(min = 40.dp).clip(MaterialTheme.shapes.small)
            .clickable(enabled = editor.enabled && editor.owner, onClick = edit),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("ЯЧЕЙКИ ЗАКЛИНАНИЙ", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Share.colors.muted)
            if (editor.owner) Icon(painterResource(Res.drawable.lucide_pencil), "Изменить ячейки",
                Modifier.size(14.dp), tint = Share.colors.muted)
        }
        for ((pool, entries) in active) {
            if (active.size > 1)
                ShareHint(if (pool == "short_rest") "Короткий отдых" else "Долгий отдых")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (row in entries.arrayValue().filterIsInstance<JsonObject>().sortedBy { it["level"].number() }) {
                    val level = row["level"].number()
                    val total = row["total"].number()
                    if (total <= 0) continue
                    val left = (total - row["used"].number()).coerceIn(0, total)
                    val editable = editor.owner && editor.enabled && pool in setOf("short_rest", "long_rest")
                    fun change(next: Int) {
                        editor.edit { listOf(spellSlotUsedPatch(editor.sheet, pool, level, total - next)) }
                    }
                    if (total <= 100) Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.width(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(level.toString(), fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 19.sp)
                            Text("КРУГ", color = Share.colors.muted, fontSize = 10.sp, lineHeight = 12.sp)
                        }
                        FlowRow {
                            for (position in 1..total) ChargeOrb("Круг $level", Share.colors.accent,
                                position <= left, if (position <= left) position - 1 else position,
                                total, editable, SpellSlotTouchHitSize, ::change)
                        }
                    } else if (editable) Counter("Круг $level", left, 0..total, ::change)
                    else ShareValueRow("Круг $level", "$left / $total")
                }
            }
        }
        if (active.isEmpty()) ShareHint("Ячейки не заданы", Modifier.padding(bottom = 6.dp))
    }
}

@Composable
private fun Modifier.dashedControl(): Modifier {
    val color = Share.colors.outline
    return clip(MaterialTheme.shapes.medium).drawBehind {
        val dash = 4.dp.toPx()
        drawRoundRect(color, cornerRadius = androidx.compose.ui.geometry.CornerRadius(10.dp.toPx()),
            style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash))))
    }
}

@Composable
internal fun BookTabs(page: SpellPage, tabs: List<JsonObject>, active: Int, select: (Int) -> Unit, add: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            tabs.forEachIndexed { index, tab ->
                val selected = active == index
                Row(Modifier.clip(MaterialTheme.shapes.small)
                    .background(if (selected) Share.colors.accent.copy(alpha = .42f) else Share.colors.surface)
                    .selectable(selected, role = androidx.compose.ui.semantics.Role.Tab) { select(index) }
                    .heightIn(min = 42.dp).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(Res.drawable.lucide_book_open), null, Modifier.size(17.dp))
                    Text(tab.label().ifBlank { "Книга заклинаний" }, fontWeight = FontWeight.Bold)
                }
            }
        }
        if (page.editor.owner) ShareIconButton(add, Modifier.dashedControl(), enabled = page.editor.enabled) {
            Icon(painterResource(Res.drawable.lucide_plus), "Добавить вкладку", Modifier.size(20.dp))
        }
    }
}

@Composable
internal fun CasterSummary(page: SpellPage, tab: JsonObject, adjust: () -> Unit) {
    val score = page.derived.calculated?.tabs?.get(tab.text("key"))?.takeUnless { page.derived.missingEffects }
    val entries = listOf(
        Triple("Базовая хар-ка", spellAbilityNames.getOrNull(tab["casting_ability"].number()).orEmpty(), Res.drawable.spell_stat_base),
        Triple("Атака заклинанием", score?.let { signed(it.attack) }.orEmpty(), Res.drawable.spell_stat_attack),
        Triple("СЛ спасброска", score?.save?.toString().orEmpty(), Res.drawable.spell_stat_save),
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrow = maxWidth <= 560.dp
        val columns = if (narrow) 2 else 4
        val height = if (narrow) SpellStatCompactHeight else SpellStatTileHeight
        val count = if (page.editor.owner && tab.text("key").isNotBlank()) 4 else 3
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (line in (0 until count).chunked(columns)) Row(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (index in line) {
                    val cell = Modifier.weight(1f).heightIn(min = height)
                    if (index == 3) {
                        Row(cell.dashedControl().clickable(enabled = page.editor.enabled, onClick = adjust).padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                            Icon(painterResource(Res.drawable.lucide_settings), null, Modifier.size(29.dp), tint = Share.colors.secondary)
                            Spacer(Modifier.width(8.dp))
                            Text("Настройки\nвкладки", fontSize = 13.sp, lineHeight = 18.sp, color = Share.colors.secondary)
                        }
                    } else {
                        val (label, value, art) = entries[index]
                        val surface = Share.colors.surface
                        Box(cell.clip(MaterialTheme.shapes.large).background(surface), contentAlignment = Alignment.CenterStart) {
                            Image(painterResource(art), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop,
                                alignment = Alignment.CenterEnd, alpha = if (narrow) .27f else .38f)
                            Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                                0f to surface, .35f to surface, 1f to surface.copy(alpha = .12f))))
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(label, color = Share.colors.muted, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp)
                                BasicText(value.ifBlank { "—" }, maxLines = 1, autoSize = TextAutoSize.StepBased(14.sp, 30.sp, 1.sp),
                                    style = MaterialTheme.typography.displayLarge.copy(color = Share.colors.text, lineHeight = 32.sp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PreparedCounts(entries: List<JsonObject>, derived: DndDerivedValues, limit: Int?) {
    val prepared = entries.filter { it["prepared"] == JsonPrimitive(true) }
        .groupBy { derived.items[it.referenceId()]?.data?.get("lvl").number() }.filterKeys { it > 0 }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.background(Share.colors.selection, MaterialTheme.shapes.small).padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(painterResource(Res.drawable.lucide_bookmark_check), null, Modifier.size(14.dp), tint = Share.colors.highlight)
            Text("Подготовлено: " + preparedSpellCount(entries, derived.items) + (limit?.let { " / $it" } ?: ""),
                fontSize = 13.sp, lineHeight = 16.sp, color = Share.colors.highlight, fontWeight = FontWeight.SemiBold)
        }
        for (level in prepared.keys.sorted()) Text("$level круг · " + prepared.getValue(level).size,
            Modifier.background(Share.colors.surface, MaterialTheme.shapes.small).padding(horizontal = 10.dp, vertical = 6.dp),
            fontSize = 12.sp, lineHeight = 16.sp, color = Share.colors.secondary)
    }
}
