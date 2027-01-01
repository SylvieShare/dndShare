package ru.dndshare.preview.creation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun OriginOptions(ctx: CreationContext, change: (CreationDraft) -> Unit) {
    val rows = ctx.variants
    val sizeOnly = rows.isNotEmpty() && rows.all { it.text("size").isNotBlank() && it.text("label") == it.text("size") }
    val sizeNote = ctx.raceData.lastOrNull { it.text("size_description").isNotBlank() }?.text("size_description")
    if (rows.isNotEmpty()) ShareSection(if (sizeOnly) "Размер персонажа" else "Происхождение") {
        val damage = remember(ctx.metadata) { ctx.metadata.suggests["12"].orEmpty().associateBy { it.id } }
        ShareAdaptiveGrid(rows, 280.dp, 3, { it.text("value") }, Modifier.selectableGroup()) { row ->
            val value = row.text("value")
            val type = row["damage_type"].referenceId() ?: row["defenses"].arrayValue().firstOrNull()
                .objectValue()["damage_type"].referenceId()
            key(ctx.draft.selected["race"], ctx.draft.selected["subrace"], value) {
                OriginOption(row, damage[type], sizeOnly, ctx.draft.raceVariant == value) {
                    change(chooseCreationVariant(ctx, value))
                }
            }
        }
        if (sizeOnly && rows.none { it.text("size_description").isNotBlank() } && sizeNote != null)
            ShareHint(sizeNote)
    } else if (sizeNote != null) ShareHint(sizeNote)

    val features = remember(ctx) { ctx.features(true, level = 20).filterNot { it.data["choice_only"] == JsonPrimitive(true) } }
    FeatureSummary(ctx, features.filter { it.data["subrace_ids"].arrayValue().isEmpty() })
    FeatureSummary(ctx, features.filter { it.data["subrace_ids"].arrayValue().isNotEmpty() }, "Способности разновидности")
    val levels = remember(ctx) { ctx.originSpellLevels() }
    GrantedSpells(ctx, levels.keys.mapNotNull(ctx.items::get), levels)
}

@Composable
private fun OriginOption(row: JsonObject, damage: Suggest?, sizeOnly: Boolean, selected: Boolean, choose: () -> Unit) {
    val tint = colorFromHex(damage?.color.orEmpty(), Share.colors.highlight)
    ShareTile(Modifier.fillMaxWidth(), selected = selected, padding = PaddingValues(12.dp), gap = 6.dp,
        color = if (selected) Share.colors.selection else Share.colors.raised) {
        Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = choose).heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            val icon = when {
                damage != null -> Res.drawable.lucide_shield
                sizeOnly -> Res.drawable.lucide_scale
                else -> Res.drawable.lucide_trees
            }
            if (damage?.iconImageUrl != null) Artwork(damage.iconImageUrl, damage.value, Modifier.size(28.dp), handbook = true, fit = true)
            else DisplayGlyph(damage?.svg.orEmpty(), damage?.value.orEmpty(), tint, Modifier.size(26.dp)) {
                Icon(painterResource(icon), damage?.value, Modifier.size(24.dp), tint)
            }
            Column(Modifier.weight(1f)) {
                Text(row.text("label").ifBlank { row.text("value") }, fontWeight = FontWeight.SemiBold)
                Text(if (selected) "Выбрано" else "Выбрать", color = Share.colors.highlight, fontSize = 12.sp, lineHeight = 16.sp)
            }
            if (selected) Icon(painterResource(Res.drawable.lucide_circle_check), null, Modifier.size(20.dp), Share.colors.highlight)
        }
        val benefits = row["benefits"].arrayValue().map { it.objectValue().text("text") }.filter(String::isNotBlank)
        if (benefits.isEmpty()) row.text("desc").takeIf(String::isNotBlank)?.let { RichDescription(it) }
        else for (benefit in benefits) ShareHint("•  $benefit")
        row.text("size_description").takeIf(String::isNotBlank)?.let { ShareHint(it) }
        val rules = row.text("description")
        if (rules.isNotBlank()) {
            var expanded by rememberSaveable { mutableStateOf(false) }
            ShareTextButton({ expanded = !expanded }) {
                Text(if (expanded) "Скрыть правила" else "Подробные правила")
            }
            if (expanded) RichDescription(rules)
        }
    }
}
