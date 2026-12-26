package ru.dndshare.preview.characters

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.Modifier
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
internal fun CombatRow(
    title: String, image: String?, icon: DrawableResource, detail: String, expanded: Boolean? = null, open: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().clickable(onClick = open).heightIn(min = 52.dp).padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (image.isNullOrBlank()) Icon(painterResource(icon), null, Modifier.size(24.dp), Share.colors.highlight)
        else Artwork(image, title, Modifier.size(34.dp), handbook = true, fit = true)
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
            if (detail.isNotBlank()) Text(detail, color = Share.colors.secondary, fontSize = 12.sp, lineHeight = 16.sp)
        }
        val angle = when (expanded) { true -> -90f; false -> 90f; null -> 0f }
        Icon(painterResource(Res.drawable.lucide_chevron_right), null, Modifier.size(16.dp).rotate(angle), Share.colors.muted)
    }
}

@Composable
private fun LinkedSpell(editor: SheetEditor, derived: DndDerivedValues, spell: CombatSpell, atSource: Boolean) {
    val api = LocalSpace.current.applications
    val action = rememberAction()
    val page = SpellPage(editor.id, editor, derived, api, action, LocalCombatSession.current,
        derived.calculated?.spells.orEmpty())
    val combat = LocalCombat.current
    val pool = combat.charge(spell)
    val detail = spell.detail(editor.sheet, combat.blocked) +
        (pool?.let { " · ${it.value} / ${it.total}" } ?: "")
    val prefix = if (atSource) (combat.sourceAction(spell)?.type ?: spell.type).actionLabel() + " · " else ""
    SpellRow(page, spell.ref, spell.tab, null, compact = true, detail = prefix + detail)
    val linked = combat.sourceAction(spell)
    if (linked != null && atSource) {
        if (linked.description.isNotBlank() && linked.description != spell.item.data.text("desc"))
            RichDescription(linked.description, derived.descriptionContext())
        for (requirement in linked.definition["requirements"].arrayValue()) {
            (requirement as? JsonPrimitive)?.contentOrNull?.let { ShareHint(it) }
        }
    }
    if (atSource && pool != null && spell.source.text("kind") != "magic_item") ChargeRow(editor, derived, pool)
    Feedback(action)
}

@Composable
internal fun SourceActions(
    editor: SheetEditor, derived: DndDerivedValues, field: String, key: String, item: CatalogueItem,
    description: String, showResources: Boolean = true,
) {
    val combat = LocalCombat.current
    val actions = combat.actionsFor(field, key)
    val spells = combat.grants(item, key)
    if (actions.isEmpty() && spells.isEmpty()) return
    val linked = spells.mapNotNull { combat.sourceAction(it)?.key }.toSet()
    val rows = actions.filterNot { it.key in linked }
    for (action in rows) key(action.key) {
        val duplicate = action.description.isNotBlank() && (description.contains(action.description) ||
            (!action.description.contains("data-rich-node") && plain(action.description).isNotBlank() &&
                plain(description).contains(plain(action.description))))
        val row = if (duplicate) action.copy(description = "") else action
        val show = showResources && action.resource != null &&
            rows.first { it.resource?.key == action.resource?.key }.key == action.key
        val header = field == "magic_items" || actions.size != 1 || action.title != item.name
        ActionCard(editor, row, derived, actionTiming(action.type).second,
            embedded = true, showResource = show, showHeader = header)
    }
    for (spell in spells) key(spell.ref.text("key")) { LinkedSpell(editor, derived, spell, true) }
}

@Composable
internal fun CombatTab(editor: SheetEditor, derived: DndDerivedValues) {
    val combat = LocalCombat.current
    val sheet = editor.sheet
    val nav = LocalNav.current
    var guide by rememberSaveable { mutableStateOf(linkArgument(nav.current, "tab") == "basic-actions") }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { ShareHeading(if (guide) "Памятка" else "Бой") }
        ShareTextButton({ guide = !guide }) {
            Icon(painterResource(if (guide) Res.drawable.lucide_zap else Res.drawable.lucide_book_open),
                null, Modifier.size(17.dp))
            Text(if (guide) " К действиям" else " Памятка")
        }
    }
    if (guide) {
        QuickRules(sheet.sourceVersion)
        return
    }
    val weapons = remember(derived) { sheet.values["weapon"].arrayValue().filterIsInstance<JsonObject>()
        .filter { it.text("uid").isNotBlank() && it.activeUnit() && it["count"].number(1) > 0 }
        .mapNotNull { weaponReadout(sheet, it, derived.items, derived.metadata) } }
    val gear = remember(derived, editor.owner) {
        if (!editor.owner) return@remember emptyList()
        inventoryInstances(sheet).filter { (entry, _) ->
            val item = derived.items[entry.inventoryReference()]
            entry.activeUnit() && entry["count"].number(1) > 0 && entry.text("uid").isNotBlank() &&
                (item?.data?.get("usable") is JsonObject ||
                    (derived.items[(entry["magic_item_id"] ?: entry["item_id"]).referenceId()]
                        ?.data?.get("confirmed_uses").arrayValue().isNotEmpty() &&
                        confirmedItemUses(sheet, derived.items, entry.text("uid")).isNotEmpty()))
        }
    }
    val linked = combat.spells.mapNotNull { combat.sourceAction(it)?.key }.toSet()
    for ((type, label) in featureActionTypes) {
        val actions = combat.actions.filter { it.type == type && it.key !in linked }
        val spells = combat.spells.filter { (combat.sourceAction(it)?.type ?: it.type) == type }
        val toggles = combat.widgets.filter { widget ->
            widget.kind == "toggle" && widget.actionType == type
        }
        if (toggles.isEmpty() && actions.isEmpty() && spells.isEmpty() && type != "action") continue
        val (icon, tint) = actionTiming(type)
        key(type) { ShareTile(Modifier.fillMaxWidth(), padding = PaddingValues(10.dp), gap = 3.dp) {
            Row(Modifier.padding(5.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Icon(painterResource(icon), null, Modifier.size(17.dp), tint)
                Text(label.uppercase(), color = tint, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                HorizontalDivider(Modifier.weight(1f), color = tint.copy(alpha = .4f))
            }
            if (type == "action") {
                for (weapon in weapons) key("weapon", weapon.entry.text("uid")) {
                    CombatWeapon(editor, derived, weapon)
                }
                for (kind in PresetAction.entries) key(kind) {
                    val info = presetAction(derived, kind)
                    CombatRow(kind.title, derived.items[kind.art]?.iconImageUrl, Res.drawable.lucide_swords,
                        "Атака " + signed(info.attack.bonus)) { editor.rolls.prompt(info.attack) }
                }
            }
            for (toggle in toggles) key("toggle", toggle.key) {
                WidgetPanel(editor, derived, toggle, compact = true)
            }
            for (action in actions) key(action.key) {
                var open by remember { mutableStateOf(false) }
                val resource = action.resource
                val cost = action.definition["resource_cost"].number()
                val meta = listOfNotNull(action.feature?.item?.name?.takeUnless { it == action.title },
                    resource?.let { "${it.value} / ${it.total}" },
                    if (cost > 0) "Расход · $cost" else null,
                    if (cost > 0 && (resource?.value ?: 0) < cost) "Недостаточно зарядов" else null)
                CombatRow(action.title, action.feature?.item?.iconImageUrl, icon, meta.joinToString(" · "), open) { open = !open }
                if (open) ActionCard(editor, action, derived, tint, showHeader = false)
            }
            for (spell in spells) key("spell", spell.ref.text("key")) { LinkedSpell(editor, derived, spell, false) }
            if (type == "action") for ((entry, _) in gear) key("item", entry.text("uid")) {
                val source = if (weapons.any { it.entry.text("uid") == entry.text("uid") }) "weapon" else "items"
                val item = derived.items[entry.inventoryReference()]
                var open by remember { mutableStateOf(false) }
                CombatRow(inventoryName(entry, derived.items), item?.iconImageUrl, Res.drawable.lucide_box,
                    "Предмет · " + entry["count"].number(1) + " шт.") { open = true }
                if (open) SheetMenu(inventoryName(entry, derived.items), item?.iconImageUrl,
                    Res.drawable.lucide_box, { open = false }) {
                    ItemUseButton(editor, derived, source, entry) { open = false }
                    for (use in confirmedItemUses(sheet, derived.items, entry.text("uid"))) {
                        SheetCommand(use.rule.text("title"), Res.drawable.lucide_zap, editor.enabled && use.error.isBlank(),
                            value = "−" + use.cost) {
                            editor.checked({ open = false }) { confirmItemUsePatches(sheet, derived.items, use.uid, use.key) }
                        }
                        SheetMenuHint(use.error)
                    }
                }
            }
        } }
    }
}

@Composable
private fun CombatWeapon(editor: SheetEditor, derived: DndDerivedValues, weapon: WeaponReadout) {
    val uid = weapon.entry.text("uid")
    var open by remember { mutableStateOf(false) }
    var damage by remember { mutableStateOf(false) }
    CombatRow(weapon.item.name, weapon.item.iconImageUrl, Res.drawable.lucide_swords,
        "Атака " + signed(weapon.attack) + " · " + weapon.expression()) { open = true }
    if (open) SheetMenu(weapon.item.name, weapon.item.iconImageUrl, Res.drawable.lucide_swords, { open = false }) {
        SheetCommand("Атака", Res.drawable.roll_attack, !editor.rolls.pending && !editor.rolls.busy,
            value = signed(weapon.attack), rollTint = Share.colors.highlight) {
            open = false
            editor.rolls.prompt(weaponAttackRequest(editor.sheet, uid, WeaponRollOptions(), derived.items, derived.metadata))
        }
        SheetCommand("Урон", Res.drawable.roll_damage, rollTint = Share.colors.warning) {
            open = false
            damage = true
        }
        for (use in weaponUseRules(editor.sheet, uid, derived.items)) {
            SheetCommand(use.rule.text("title"), Res.drawable.lucide_zap, use.error == null && editor.enabled) {
                open = false
                editor.rolls.prompt(weaponAttackRequest(editor.sheet, uid, WeaponRollOptions(useKey = use.rule.text("key")),
                    derived.items, derived.metadata))
            }
            SheetMenuHint(use.error.orEmpty())
        }
    }
    if (damage) AttackOptions(editor, derived, weapon, true, close = { damage = false })
}
