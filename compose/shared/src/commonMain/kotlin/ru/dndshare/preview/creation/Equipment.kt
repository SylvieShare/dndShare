package ru.dndshare.preview.creation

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
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.data.Library
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal val LocalWizardReader = staticCompositionLocalOf<@Composable (CatalogueItem, Library) -> Unit> {
    error("Wizard reader missing")
}

@Composable
internal fun InspectProduct(item: CatalogueItem, library: Library, close: () -> Unit) {
    val reader = LocalWizardReader.current
    FormDialog(onDismissRequest = close, scrollable = true, title = { ShareHeading(item.name) },
        confirmButton = { ShareTextButton(close) { Text("Закрыть") } },
        text = { Column(Modifier.fillMaxWidth()) { reader(item, library) } })
}

@Composable
internal fun ProductLabel(
    item: CatalogueItem?, name: String, subtitle: String, modifier: Modifier = Modifier,
    inspect: ((CatalogueItem) -> Unit)? = null,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (item?.iconImageUrl != null) Artwork(item.iconImageUrl, name, Modifier.size(36.dp), handbook = true, fit = true)
        else Icon(painterResource(Res.drawable.lucide_box), null, Modifier.size(22.dp), Share.colors.muted)
        Column(Modifier.weight(1f)) {
            Text(name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp)
            if (subtitle.isNotBlank()) Text(subtitle, color = Share.colors.secondary, fontSize = 12.sp, lineHeight = 16.sp)
        }
        if (item != null && inspect != null) ShareIconButton({ inspect(item) }, Modifier.size(38.dp)) {
            Icon(painterResource(Res.drawable.lucide_book_open), "Описание · " + name, Modifier.size(17.dp))
        }
    }
}

@Composable
private fun KitContents(ctx: CreationContext, items: List<JsonObject>, gold: Int, inspect: (CatalogueItem) -> Unit) {
    for (row in items) {
        val item = ctx.items[row["item_id"].referenceId()]
        val count = row["count"].number(1)
        val length = row["params"].objectValue()["length_ft"].number()
        val detail = listOfNotNull(if (count > 1) "$count шт." else null, if (length > 0) "$length фт." else null)
        ProductLabel(item, item?.name ?: row.text("name"), detail.joinToString(" · "), Modifier.fillMaxWidth(), inspect)
    }
    if (gold > 0) Text("$gold зм", color = Share.colors.warning, fontWeight = FontWeight.Bold)
}

@Composable
private fun KitPicks(
    ctx: CreationContext, group: String, picks: List<EquipmentPick>, inspect: (CatalogueItem) -> Unit,
    change: (CreationDraft) -> Unit,
) {
    val values = ctx.draft.equipmentChoices[group].objectValue()["picks"].objectValue()
    for (pick in picks) key(group, pick.key) {
        val selected = values[pick.key].arrayValue()
        repeat(pick.count) { i ->
            val current = selected.getOrNull(i).referenceId()
            val item = pick.options.firstOrNull { it.id == current }
            val label = pick.label + if (pick.count > 1) " · " + (i + 1) else ""
            if (pick.options.isEmpty()) ShareHint("$label · Нет доступных вариантов")
            else Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    ChooseRow(label, pick.options.map { it.id.toString() to it.name }, listOfNotNull(item?.id?.toString())) {
                        change(ctx.draft.pickEquipment(group, pick, i, it.toLong()))
                    }
                }
                if (item != null) ShareIconButton({ inspect(item) }, Modifier.size(40.dp)) {
                    Icon(painterResource(Res.drawable.lucide_book_open), "Описание · " + item.name, Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
internal fun Equipment(ctx: CreationContext, change: (CreationDraft) -> Unit) {
    val plan = remember(ctx.allItems, ctx.draft.contentSources, ctx.item("charClass")) { equipmentPlan(ctx) } ?: return
    var inspected by remember { mutableStateOf<CatalogueItem?>(null) }
    val inspect: (CatalogueItem) -> Unit = { inspected = it }
    for ((index, group) in plan.groups.withIndex()) key(group.id) {
        ShareSection(group.label.ifBlank { "Выбор " + (index + 1) }) {
            val current = ctx.draft.equipmentChoices[group.id].objectValue().text("optionId")
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns = if (maxWidth >= 570.dp && group.branches.size == 2) 2 else 1
                val width = (maxWidth - 8.dp * (columns - 1)) / columns
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((pos, branch) in group.branches.withIndex()) key(branch.id) {
                        val selected = group.branches.size == 1 || current == branch.id
                        ShareTile(Modifier.width(width), selected = selected, padding = PaddingValues(11.dp),
                            color = if (selected) Share.colors.selection else Share.colors.raised,
                            onClick = { change(ctx.draft.selectEquipment(group, branch)) }) {
                            val single = branch.items.singleOrNull()
                            val namedItem = single != null && single.text("name").equals(branch.label, ignoreCase = true)
                            if (!namedItem) Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(branch.label.ifBlank { "Вариант " + (pos + 1) }, Modifier.weight(1f),
                                    fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                if (selected) Icon(painterResource(Res.drawable.lucide_circle_check), "Выбрано",
                                    Modifier.size(18.dp), Share.colors.highlight)
                            }
                            if (namedItem && selected) Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) { KitContents(ctx, branch.items, branch.gold, inspect) }
                                Icon(painterResource(Res.drawable.lucide_circle_check), "Выбрано", Modifier.size(18.dp), Share.colors.highlight)
                            } else KitContents(ctx, branch.items, branch.gold, inspect)
                            if (selected) KitPicks(ctx, group.id, branch.picks, inspect, change)
                            else for (pick in branch.picks) ShareHint(pick.label + " · " + pick.count + " на выбор")
                        }
                    }
                }
            }
        }
    }
    if (plan.fixed.isNotEmpty() || plan.fixedPicks.isNotEmpty() || plan.gold > 0) ShareSection("Входит в комплект") {
        KitContents(ctx, plan.fixed, plan.gold, inspect)
        KitPicks(ctx, "__fixed", plan.fixedPicks, inspect, change)
    }
    inspected?.let { InspectProduct(it, Library(ctx.metadata, ctx.items)) { inspected = null } }
}

@Composable
internal fun EquipmentSummary(ctx: CreationContext, items: List<JsonObject>, gold: Int) {
    if (items.isEmpty() && gold <= 0) return
    var inspected by remember { mutableStateOf<CatalogueItem?>(null) }
    ShareSection("Стартовый комплект") { KitContents(ctx, items, gold) { inspected = it } }
    inspected?.let { InspectProduct(it, Library(ctx.metadata, ctx.items)) { inspected = null } }
}
