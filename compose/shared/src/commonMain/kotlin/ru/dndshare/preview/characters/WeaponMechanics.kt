package ru.dndshare.preview.characters

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.Role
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
internal fun WeaponProperties(view: WeaponReadout, derived: DndDerivedValues) {
    val tags = derived.metadata.suggests["14"].orEmpty()
    val properties = remember(view, tags) {
        val raw = view.item.data["tags"].arrayValue()
        view.properties.mapIndexedNotNull { index, label ->
            val id = raw.getOrNull(index).referenceId()
            val word = if (id != null) tags.find { it.id == id } else tags.find { it.value == label }
            word ?: label.takeIf { it.isNotBlank() && it.toLongOrNull() == null }?.let { Suggest(0, 14, it) }
        }.distinctBy { it.id to it.value }
    }
    if (properties.isEmpty()) return
    var description by remember(view.entry.text("uid")) { mutableStateOf<Suggest?>(null) }
    FlowRow(Modifier.padding(top = 5.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (word in properties) {
            val color = if (description == word) Share.colors.highlight else Share.colors.secondary
            Row(Modifier.clickable(role = Role.Button, onClickLabel = "Описание свойства") { description = word }
                .sizeIn(minWidth = 44.dp, minHeight = 44.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!word.iconImageUrl.isNullOrBlank()) {
                    Artwork(word.iconImageUrl, "", Modifier.size(22.dp), handbook = true, fit = true)
                }
                Text(word.value, Modifier.drawWithCache {
                    val dash = 2.dp.toPx()
                    val pattern = PathEffect.dashPathEffect(floatArrayOf(dash, dash))
                    val y = size.height - .75.dp.toPx()
                    onDrawWithContent {
                        drawContent()
                        drawLine(color.copy(alpha = .75f), Offset(0f, y), Offset(size.width, y),
                            strokeWidth = 1.dp.toPx(), pathEffect = pattern)
                    }
                }.padding(bottom = 1.dp), color = color, fontSize = 12.sp, lineHeight = 15.sp)
            }
        }
    }
    description?.let { word ->
        HighlightOpenWeapon()
        ShareActionMenu({ description = null }, anchor = ShareMenuAnchor.Pointer, width = 300.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!word.iconImageUrl.isNullOrBlank()) {
                    Artwork(word.iconImageUrl, word.value, Modifier.padding(start = 10.dp).size(28.dp),
                        handbook = true, fit = true)
                }
                ShareMenuLabel(word.value)
            }
            Box(Modifier.padding(10.dp)) { RichDescription(word.desc.orEmpty().ifBlank { "Описание свойства пока недоступно." }) }
        }
    }
}

private val LocalWeaponIcon = staticCompositionLocalOf<String?> { null }

@Composable
internal fun WeaponMechanic(
    editor: SheetEditor, derived: DndDerivedValues, kind: String, title: String, icon: DrawableResource,
    pools: List<ResourceControl> = emptyList(), expanded: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    var open by remember(expanded) { mutableStateOf(expanded) }
    val color = Share.colors.highlight
    val image = LocalWeaponIcon.current
    val inline = pools.singleOrNull()?.takeIf { it.total in 1..3 }
    val angle by animateFloatAsState(if (open) -90f else 90f)
    Column(Modifier.padding(top = 6.dp).fillMaxWidth()) {
        WorkspaceDivider(ink = color.copy(alpha = .45f))
        Row(Modifier.fillMaxWidth().clickable { open = !open }.heightIn(min = 52.dp)
            .padding(horizontal = 8.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (image.isNullOrBlank()) Icon(painterResource(icon), null, Modifier.size(22.dp), tint = color)
            else Artwork(image, title, Modifier.size(32.dp), handbook = true, fit = true)
            Column(Modifier.weight(1f)) {
                ShareTitle(title.ifBlank { kind }, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
                if (title.isNotBlank()) Text(kind, color = Share.colors.secondary, fontSize = 12.sp, lineHeight = 16.sp)
            }
            if (inline != null) {
                val tint = colorFromHex(resourceDisplayColor(inline, derived.items), color)
                Row {
                    for (i in 1..inline.total) ChargeOrb(inline.title, tint, i <= inline.value,
                        resourcePosition(inline, i), inline.total, editor.enabled) { next ->
                        editor.edit { resourceChangePatches(editor.sheet, inline, next, derived.items) }
                    }
                }
            } else if (pools.size == 1) ShareHint("${pools[0].value} / ${pools[0].total}")
            Icon(painterResource(Res.drawable.lucide_chevron_right), if (open) "Свернуть" else "Развернуть",
                Modifier.size(16.dp).rotate(angle), tint = Share.colors.secondary)
        }
        AnimatedVisibility(open, enter = expandVertically(tween(210), Alignment.Top),
            exit = shrinkVertically(tween(170), Alignment.Top)) {
            Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (resource in pools) {
                    if (resource != inline) ChargeRow(editor, derived, resource)
                    else {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            ShareHint("${resource.value} из ${resource.total}")
                            RecoveryIcons(derived, listOf(resource))
                        }
                    }
                }
                content()
            }
        }
    }
}

@Composable
internal fun WeaponMechanics(
    editor: SheetEditor, derived: DndDerivedValues, view: WeaponReadout, source: CatalogueItem,
    resources: List<ResourceControl>, active: Boolean, uses: List<WeaponUseRule>,
) {
    val image = source.iconImageUrl ?: view.item.iconImageUrl ?: derived.items[view.entry["item_id"].referenceId()]?.iconImageUrl
    CompositionLocalProvider(LocalWeaponIcon provides image) {
        WeaponEffects(editor, derived, view, source, resources, active, uses)
    }
}

@Composable
private fun WeaponEffects(
    editor: SheetEditor, derived: DndDerivedValues, view: WeaponReadout, source: CatalogueItem,
    resources: List<ResourceControl>, active: Boolean, uses: List<WeaponUseRule>,
) {
    val uid = view.entry.text("uid")
    if (uid.isBlank()) return
    val magic = view.entry["params"].objectValue()["magic"].objectValue()
    val lost = magic["lost"] == JsonPrimitive(true)
    val bindings = remember(source, resources) { WeaponPanelResources(source, resources) }
    val sheet = editor.sheet
    SourceActions(editor, derived, "magic_items", uid, source, "", showResources = false)
    for (use in uses) key("use:" + use.rule.text("key")) {
        WeaponUseBlock(editor, derived, view, use, bindings["use:" + use.rule.text("key")])
    }
    if (!lost && view.entry["count"].number(1) > 0) {
        for (raw in source.data["weapon_notes"].arrayValue()) {
            val note = raw.objectValue()
            val show = when (note.text("when")) {
                "always" -> true
                "attuned" -> magic["attuned"] == JsonPrimitive(true)
                "active" -> active || source.typeId != 19L
                else -> false
            }
            if (show && note.text("description").isNotBlank()) key("note:" + note.text("key")) {
                WeaponMechanic(editor, derived, "Свойство", note.text("title"), Res.drawable.lucide_book_open,
                    bindings["note:" + note.text("key")]) { RichDescription(note.text("description")) }
            }
        }
    }
    for (use in confirmedItemUses(sheet, derived.items, uid)) key("confirm:" + use.key) {
        val title = use.rule.text("title").ifBlank { "Применить" }
        WeaponMechanic(editor, derived, "Применение", title, Res.drawable.lucide_zap, bindings["confirmed:" + use.key]) {
            use.rule.text("description").takeIf(String::isNotBlank)?.let { RichDescription(it) }
            if (use.error.isNotBlank()) ShareHint(use.error)
            if (editor.owner) {
                var confirm by remember { mutableStateOf(false) }
                ShareButton({ confirm = true }, enabled = editor.enabled && use.error.isBlank()) {
                    Text(use.rule.text("confirm_label").ifBlank { "Применить" })
                }
                if (confirm) ShareDialog(onDismissRequest = { confirm = false },
                    title = { ShareHeading(title) }, text = { Text("Будет потрачено · " + use.cost) },
                    confirmButton = { ShareButton({
                        editor.checked({ confirm = false }) { confirmItemUsePatches(editor.sheet, derived.items, uid, use.key) }
                    }, enabled = editor.enabled && use.error.isBlank()) { Text("Подтвердить") } },
                    dismissButton = { ShareTextButton({ confirm = false }) { Text("Отмена") } })
            }
        }
    }
    if (source.data["selected_target"] is JsonObject) {
        selectedWeaponTargets(sheet, derived.items).find { it.uid == uid }?.let {
            if (it.active || it.state.isNotEmpty()) WeaponTarget(editor, derived, it)
        }
    }
    weaponBonusTransfer(sheet, view.entry, source)?.let { transfer ->
        WeaponMechanic(editor, derived, "Бонус к КД · " + signed(transfer.value),
            transfer.title, Res.drawable.lucide_shield) {
            if (transfer.condition.isNotBlank()) ShareHint(transfer.condition)
            ShareHint("Оружие " + signed(view.magicBonus) + "   ·   КД " + signed(transfer.value))
            if (!transfer.active) ShareHint("Перенос недоступен, пока свойства оружия неактивны.")
            if (editor.owner && transfer.active) ShareEditorSegments((0..transfer.max).map { signed(it) }, transfer.selected, editor.enabled,
                { amount ->
                    if (amount != transfer.selected)
                        editor.edit { weaponBonusTransferPatch(sheet, derived.items, uid, amount) }
                }) { _, color -> Icon(painterResource(Res.drawable.lucide_shield), null, Modifier.size(16.dp), tint = color) }
        }
    }
    if (magic["last_charge_check"] is JsonObject) LastCharge(editor, uid)
    if (active) {
        val links = statusEffectLinks(source)
        if (links.isNotEmpty()) WeaponMechanic(editor, derived, "Связанные состояния", "Эффекты оружия",
            Res.drawable.lucide_sparkles, bindings["effects"]) {
            for (link in links) {
                val effect = derived.items[statusEffectId(link)]
                val target = when (link.text("target")) {
                    "self" -> "На себя"
                    "other" -> "На цель"
                    else -> "Эффект"
                }
                Text(target, color = Share.colors.highlight, fontWeight = FontWeight.SemiBold)
                if (link.text("condition").isNotBlank()) RichDescription(link.text("condition"))
                ShareTile(Modifier.fillMaxWidth(), padding = PaddingValues(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (effect?.iconImageUrl != null) Artwork(effect.iconImageUrl, effect.name,
                            Modifier.size(32.dp), handbook = true, fit = true)
                        Text(effect?.name ?: link["effect"].objectValue().label().ifBlank { "Состояние" }, fontWeight = FontWeight.Bold)
                    }
                    effect?.data?.text("desc")?.takeIf(String::isNotBlank)?.let { RichDescription(it) }
                }
            }
        }
        for ((group, type) in listOf("weapon_damage" to "damage", "feature_actions" to "action")) {
            for (raw in source.data[group].arrayValue()) {
                val rule = raw.objectValue()
                val key = type + ":" + rule.text("key")
                if (bindings[key].isEmpty()) continue
                key(key) {
                    if (type == "action") {
                        for (pool in bindings[key]) ChargeRow(editor, derived, pool)
                    } else WeaponMechanic(editor, derived, "Урон",
                        rule.text("title").ifBlank { rule.text("label").ifBlank { source.name } },
                        Res.drawable.lucide_zap, bindings[key]) {
                        for (field in listOf("description","condition")) rule.text(field).takeIf(String::isNotBlank)?.let { RichDescription(it) }
                        if (rule.text("dice").isNotBlank()) {
                            val damageType = derived.metadata.suggests["12"]?.find { it.id == rule["damage_type"].referenceId() }
                            val term = SheetDamageTerm(rule["dice_count"].number(1).toString() + rule.text("dice"),
                                damageType?.value.orEmpty(), damageType?.color.orEmpty())
                            DiceExpression(term.typedExpression())
                        }
                        if (rule["resource_cost"].number() > 0) ShareHint("Расход · " + rule["resource_cost"].number())
                    }
                }
            }
        }
    }
    for (pool in bindings.unassigned) ChargeRow(editor, derived, pool)
}
