package ru.dndshare.preview.characters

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

private val groups = listOf(
    FeatureSection.Class to "Классовые способности",
    FeatureSection.Race to "Расовые способности",
    FeatureSection.Feat to "Черты",
    FeatureSection.Story to "Сюжетные способности",
)

@Composable
internal fun Abilities(editor: SheetEditor, derived: DndDerivedValues) {
    if (!LocalSheetSidePanels.current) SheetUtilities(editor, derived)
    var manager by remember { mutableStateOf<FeatureSection?>(null) }
    val sheet = editor.sheet
    val manage = editor.owner && sheet.sourceVersionId != null
    val pools = remember(derived) {
        resourceControls(sheet, derived.items, limits = derived.metrics.rest.pools)
            .groupBy { pool -> pool.owner?.let { it.valueId to it.entryKey } }
    }
    val missingGroups = groups.filter { (section, _) -> sheet.values[section.field].arrayValue().isEmpty() }
    for ((section, title) in groups) {
        val entries = sheet.values[section.field].arrayValue()
        if (entries.isEmpty()) continue
        key(section) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { SectionHeading(title, entries.size) }
                if (manage) ShareIconButton({ manager = section }, Modifier.size(40.dp), enabled = editor.enabled) {
                    Icon(painterResource(Res.drawable.lucide_plus), "Добавить · " + title,
                        Modifier.size(19.dp), tint = Share.colors.highlight)
                }
            }
            for ((index, raw) in entries.withIndex()) {
                val entry = raw.objectValue()
                val id = raw.referenceId() ?: entry["item_id"].referenceId()
                val item = derived.items[id]
                val instance = entry.text("uid").ifBlank { id?.toString().orEmpty() }
                key(entry.text("uid").ifBlank { index.toString() }, id) {
                    if (item == null) {
                        ShareTile(Modifier.fillMaxWidth()) {
                            ShareTitle(entry.label().ifBlank { "Способность №" + (id ?: "—") })
                            ShareHint("Нет данных справочника")
                        }
                    } else {
                        AbilityCard(editor, derived, section, OwnedFeature(item, entry, section.field),
                            pools[section.field to instance].orEmpty()) { manager = section }
                    }
                }
            }
        }
    }
    if (manage && missingGroups.isNotEmpty()) {
        var add by remember { mutableStateOf(false) }
        Box {
            val only = missingGroups.singleOrNull()?.first
            val label = when (only) {
                FeatureSection.Class -> "Добавить классовую способность"
                FeatureSection.Race -> "Добавить расовую способность"
                FeatureSection.Story -> "Добавить сюжетную способность"
                FeatureSection.Feat -> "Добавить черту"
                null -> "Добавить способность или черту"
            }
            ShareSecondaryButton({ if (only != null) manager = only else add = true },
                Modifier.fillMaxWidth(), enabled = editor.enabled) {
                Icon(painterResource(Res.drawable.lucide_plus), null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(label)
            }
            if (add) ShareActionMenu({ add = false }, anchor = ShareMenuAnchor.Pointer) {
                for ((section, title) in missingGroups) SheetCommand(title, Res.drawable.lucide_plus) {
                    add = false
                    manager = section
                }
            }
        }
    }
    FeatureManager(editor, derived, manager) { manager = null }
}

@Composable
private fun AbilityCard(
    editor: SheetEditor, derived: DndDerivedValues, section: FeatureSection,
    feature: OwnedFeature, pools: List<ResourceControl>, manage: () -> Unit,
) {
    val item = feature.item
    val entry = feature.entry
    val sheet = editor.sheet
    val nav = LocalNav.current
    val canManage = editor.owner && sheet.sourceVersionId != null
    val nested = entry["selection_source"].referenceId() != null || item.data["selection_parent_id"].referenceId() != null
    val parent = item.data["ability_selection"] is JsonObject
    val slots = if (parent) abilitySelectionCount(item, sheet) else 0
    val learned = if (parent) selectedAbilityEntries(sheet, item.id, derived.items).size else 0
    val canChoose = canManage && learned < slots
    val scale = remember(item, sheet) { abilityScalingLabel(item.data, ownerLevel(item.data, sheet)) }
    val onlyAction = LocalCombat.current.actionsFor(feature.key, featureEntryKey(feature)).singleOrNull()
        ?.takeIf { it.title == item.name }
    val toggles = LocalCombat.current.togglesFor(feature)
    val timing = onlyAction?.type ?: toggles.mapNotNull { it.actionType }.distinct().singleOrNull()
    val summaries = remember(derived, entry, item) { featureChoiceLabels(item, entry, derived) }
    val reasons = remember(derived, item) {
        if (section == FeatureSection.Feat) sheetFeatRequirements(sheet, item, derived.items, derived.metadata)
        else emptyList()
    }
    val inactive = section == FeatureSection.Feat && (entry["requirements_met"] == JsonPrimitive(false) || reasons.isNotEmpty())
    val description = if (section == FeatureSection.Feat) item.data.text("description").ifBlank { item.data.text("desc") }
        else item.data.text("desc").ifBlank { item.data.text("description") }
    var menu by remember { mutableStateOf(false) }
    var choose by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf(false) }
    val fallback = when (section) {
        FeatureSection.Class -> Res.drawable.lucide_award
        FeatureSection.Race -> Res.drawable.lucide_users
        FeatureSection.Story -> Res.drawable.lucide_book_open
        FeatureSection.Feat -> Res.drawable.lucide_sparkles
    }
    Box(Modifier.fillMaxWidth()) {
        ShareTile(Modifier.fillMaxWidth(), onClick = { menu = true }, selected = menu || choose || remove,
            padding = PaddingValues(12.dp), gap = 7.dp) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!item.iconImageUrl.isNullOrBlank()) {
                    Artwork(item.iconImageUrl, item.name, Modifier.size(46.dp), handbook = true, fit = true)
                } else {
                    val art = when (section) {
                        FeatureSection.Class -> Res.drawable.tab_features
                        FeatureSection.Race -> Res.drawable.tab_identity
                        FeatureSection.Story -> Res.drawable.tab_reference
                        FeatureSection.Feat -> Res.drawable.tab_magic
                    }
                    GameIcon(painterResource(art), null, size = 34.dp, mode = GameIconMode.Tinted, tint = Share.colors.highlight)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(item.name, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        if (timing != null && !inactive) {
                            val (icon, tint) = actionTiming(timing)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(painterResource(icon), null, Modifier.size(14.dp), tint)
                                Text(timing.actionLabel(), fontSize = 12.sp, color = tint)
                            }
                        }
                        if (scale.isNotBlank()) Text(scale, color = Share.colors.highlight, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        if (parent) Text("Выбрано $learned из $slots", color = Share.colors.secondary, fontSize = 13.sp)
                        for (pool in pools) {
                            val label = if (pools.size == 1) "" else pool.title + " · "
                            Text(label + "${pool.value} / ${pool.total}", fontSize = 13.sp, color = Share.colors.highlight)
                        }
                        RecoveryIcons(derived, pools, item.data)
                    }
                }
                Icon(painterResource(Res.drawable.lucide_ellipsis), "Действия · " + item.name, Modifier.size(19.dp), Share.colors.muted)
            }
            for (summary in summaries) Text(summary, color = Share.colors.highlight, fontSize = 13.sp)
            if (description.isNotBlank()) {
                CompositionLocalProvider(LocalReadingStyle provides MaterialTheme.typography.bodyMedium.copy(
                    color = Share.colors.secondary, fontSize = 14.sp, lineHeight = 20.sp)) {
                    RichDescription(description, derived.descriptionContext())
                }
            }
            if (inactive) {
                Text("Требования не выполнены", color = Share.colors.danger, fontWeight = FontWeight.Bold)
                if (reasons.isNotEmpty()) ShareHint(reasons.joinToString(" · "))
            } else {
                SourceActions(editor, derived, feature.key, featureEntryKey(feature), item, description)
                AbilityEffects(editor, derived, feature)
            }
            if (canChoose) ShareSecondaryButton({ choose = true }, enabled = editor.enabled) { Text("Выбрать способности") }
        }
        if (menu) SheetMenu(item.name, item.iconImageUrl, fallback, { menu = false }, item.nameEn, openDescription = {
            menu = false
            nav.go(itemAddress(item.id, sheet.sourceVersionId))
        }) {
            if (editor.owner && !inactive) for (toggle in toggles) {
                SheetCommand(toggle.buttonLabel(), Res.drawable.lucide_zap, editor.enabled && toggle.canToggle()) {
                    menu = false
                    editor.edit { featureWidgetPatches(sheet, toggle.key, derived.items) }
                }
            }
            if (editor.owner && !inactive) for (pool in pools.filterNot { pool -> toggles.any { it.resource?.key == pool.key } }) {
                SheetCommand(if (pools.size == 1) "Использовать" else pool.title, Res.drawable.lucide_zap,
                    editor.enabled && pool.value > 0, value = "${pool.value} / ${pool.total}") {
                    menu = false
                    editor.edit { resourceChangePatches(sheet, pool, pool.value - 1, derived.items) }
                }
            }
            if (canChoose) SheetCommand("Выбрать способности", Res.drawable.lucide_circle_check, editor.enabled) {
                menu = false
                choose = true
            }
            if (canManage) {
                SheetCommand("Управление способностями", Res.drawable.lucide_settings, editor.enabled) {
                    menu = false
                    manage()
                }
                if (!nested && entry.referenceId() != null) SheetRemove("Убрать из листа", editor.enabled) {
                    menu = false
                    remove = true
                }
            } else SheetMenuHint("Описание доступно по кнопке с книгой")
        }
    }
    if (choose) AbilityPicker(editor, derived, item) { choose = false }
    if (remove) ConfirmFeatureRemoval(editor, derived, section, entry, { remove = false }, { remove = false })
}

@Composable
private fun AbilityEffects(editor: SheetEditor, derived: DndDerivedValues, feature: OwnedFeature) {
    for (effect in abilityPassives(feature, editor.sheet)) {
        val tint = when (effect.text("tone")) {
            "danger" -> Share.colors.danger
            "success" -> Share.colors.success
            "warning" -> Share.colors.warning
            else -> Share.colors.info
        }
        val detail = effect.text("description")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Icon(painterResource(Res.drawable.lucide_sparkles), null, Modifier.size(16.dp), tint = tint)
            Column {
                Text(effect.text("title"), color = tint, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                if (detail.isNotBlank()) ShareHint(detail)
            }
        }
    }
    val toggles = LocalCombat.current.togglesFor(feature)
    for (toggle in toggles) WidgetToggle(editor, derived, toggle)
    for (link in statusEffectLinks(feature.item)) {
        if (toggles.any { it.link == link }) continue
        val effect = derived.items[statusEffectId(link)]
        val name = effect?.name ?: "Состояние №" + statusEffectId(link)
        if (!editor.owner || link.text("target") == "other") {
            ShareHint(if (link.text("target") == "other") "На цель · $name" else name)
            continue
        }
        val active = linkedStatusActive(editor.sheet, feature, link)
        ShareChip(selected = active, enabled = editor.enabled && effect != null, onClick = {
            editor.edit { listOf(toggleLinkedStatus(editor.sheet, feature, link, derived.items)) }
        }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val tint = when {
                    !editor.enabled || effect == null -> Share.colors.muted
                    active -> Share.colors.highlight
                    else -> Share.colors.success
                }
                Icon(painterResource(Res.drawable.lucide_activity), null, Modifier.size(16.dp), tint = tint)
                Text(if (active) "Снять · $name" else "Добавить · $name", color = tint)
            }
        }
    }
}
