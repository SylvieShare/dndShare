package ru.dndshare.preview.characters

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

internal fun FeatureWidget.buttonLabel() =
    if (active) definition.text("active_label").ifBlank { "Отключить" }
    else definition.text("inactive_label").ifBlank { "Активировать" }

internal fun FeatureWidget.canToggle() = active || (unavailable.isBlank() &&
    (unlimited || resource?.let { it.total > 0 && it.value <= 0 } != true))

@Composable
private fun FeatureWidget.tone() = when (definition.text("tone")) {
    "danger" -> Share.colors.danger
    "warning" -> Share.colors.warning
    "success" -> Share.colors.success
    "info" -> Share.colors.info
    else -> Share.colors.highlight
}

@Composable
internal fun WidgetToggle(editor: SheetEditor, derived: DndDerivedValues, widget: FeatureWidget) {
    val tint = widget.tone()
    if (!editor.owner) {
        Text(if (widget.active) "Активно" else "Неактивно", color = tint, fontSize = 13.sp)
        return
    }
    val enabled = editor.enabled && widget.canToggle()
    Surface(onClick = { editor.edit { featureWidgetPatches(editor.sheet, widget.key, derived.items) } },
        enabled = enabled, shape = MaterialTheme.shapes.small,
        color = tint.copy(alpha = if (widget.active) .23f else .10f),
        contentColor = if (enabled) tint else Share.colors.muted) {
        Row(Modifier.heightIn(min = 40.dp).padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(painterResource(if (widget.active) Res.drawable.lucide_circle_check else Res.drawable.lucide_zap),
                null, Modifier.size(17.dp))
            Text(widget.buttonLabel(), fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
internal fun FeatureControls(editor: SheetEditor, derived: DndDerivedValues) {
    for (widget in LocalCombat.current.widgets) key(widget.key) {
        WidgetPanel(editor, derived, widget)
    }
}

@Composable
internal fun WidgetPanel(editor: SheetEditor, derived: DndDerivedValues, widget: FeatureWidget, compact: Boolean = false) {
    val tint = widget.tone()
    val item = widget.feature.item
    val definition = widget.definition
    val pool = widget.resource
    val caption = widget.unavailable.ifBlank { definition.text("description") }
    val background = androidx.compose.ui.graphics.lerp(Share.colors.surface, tint, if (widget.active) .12f else .045f)
    ShareTile(Modifier.fillMaxWidth(), color = background, padding = PaddingValues(12.dp), gap = 9.dp) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!item.iconImageUrl.isNullOrBlank()) Artwork(item.iconImageUrl, widget.title,
                Modifier.size(44.dp), handbook = true, fit = true)
            else GameIcon(painterResource(Res.drawable.tab_features), null, size = 34.dp,
                mode = GameIconMode.Tinted, tint = tint)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(widget.title, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 21.sp)
                if (caption.isNotBlank()) Text(caption, color = Share.colors.secondary, fontSize = 13.sp, lineHeight = 17.sp)
            }
            if (widget.value.isNotBlank()) {
                if (definition.text("value_source") == "weapon_damage")
                    DiceExpression(widget.value.replace('к', 'd'), tint, tint)
                else Text(widget.value, Modifier.widthIn(max = 106.dp), color = tint,
                    fontWeight = FontWeight.ExtraBold, fontSize = if (widget.value.length > 8) 15.sp else 25.sp)
            }
        }
        if (!compact) {
            for (raw in definition["details"].arrayValue()) {
                val text = (raw as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (text.isBlank()) continue
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.padding(top = 7.dp).size(5.dp).background(tint, MaterialTheme.shapes.extraSmall))
                    Text(text, color = Share.colors.secondary, fontSize = 14.sp, lineHeight = 19.sp)
                }
            }
            for (note in widget.notes.filterNot { it.definition == definition }) {
                Column(Modifier.fillMaxWidth().background(tint.copy(alpha = .08f), MaterialTheme.shapes.small).padding(9.dp)) {
                    Text(note.title, fontWeight = FontWeight.Bold, color = tint, fontSize = 13.sp)
                    val detail = listOf(note.definition.text("description"), note.value).filter { it.isNotBlank() }
                    if (detail.isNotEmpty()) ShareHint(detail.joinToString(" · "))
                }
            }
        }
        if (pool != null || widget.unlimited || widget.kind == "toggle") {
            HorizontalDivider(color = tint.copy(alpha = .22f))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (widget.active) Text("Активно", color = tint, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                else if (!compact) widget.actionType?.let {
                    val (icon, color) = actionTiming(it)
                    Icon(painterResource(icon), null, Modifier.size(15.dp), color)
                    Text(it.actionLabel(), color = color, fontSize = 13.sp)
                }
                Spacer(Modifier.weight(1f))
                if (widget.unlimited) ShareHint("Без ограничений")
                else if (pool != null) {
                    Text("${pool.value} / ${pool.total}", color = tint, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    RecoveryIcons(derived, listOf(pool))
                }
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                if (pool != null && !widget.unlimited)
                    ChargeRow(editor, derived, pool, pool.title, Modifier.wrapContentWidth())
                if (widget.kind == "toggle") WidgetToggle(editor, derived, widget)
            }
        }
    }
}
