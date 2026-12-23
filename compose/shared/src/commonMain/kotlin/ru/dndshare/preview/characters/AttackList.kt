package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import org.jetbrains.compose.resources.DrawableResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun AttackList(editor: SheetEditor, derived: DndDerivedValues) {
    val sheet = editor.sheet
    val entries = sheet.values["weapon"].arrayValue().filterIsInstance<JsonObject>()
    var adding by remember { mutableStateOf(false) }
    val sources=remember(derived) { resourceControls(sheet,derived.items).filter { it.owner?.valueId=="magic_items" }
        .groupBy { it.owner?.entryKey } }
    Column(Modifier.fillMaxWidth().padding(top = if (entries.isEmpty()) 16.dp else 0.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val order = entries.map { it.text("uid") }
        val bleed = if (LocalWindow.current == ShareWindow.Desktop) 0.dp else 16.dp
        val texture = painterResource(Res.drawable.roster_selection)
        val views = remember(derived, entries) {
            entries.associateWith { weaponReadout(sheet, it, derived.items, derived.metadata) }
        }
        ShareInteractionTheme(Share.interaction.copy(haptics = true)) {
            ShareRoughList(entries, { it.text("uid") }, bleed = bleed, texture = texture,
                onMove = if (editor.enabled) ({ uid, destination ->
                    editor.edit { listOf(weaponOrderPatch(order, uid, destination)) }
                }) else null,
                canDrag = { it["params"].objectValue()["creation"].objectValue()["expired"] != JsonPrimitive(true) },
                preview = { entry ->
                    val item = views[entry]?.item
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        val image = item?.iconImageUrl ?: derived.items[entry["item_id"].referenceId()]?.iconImageUrl
                        if (image != null) Artwork(image, item?.name.orEmpty(),
                            Modifier.size(36.dp), handbook = true, fit = true)
                        else Icon(painterResource(Res.drawable.lucide_swords), null, tint = Share.colors.highlight)
                        ShareTitle(item?.name.orEmpty(), Modifier.weight(1f), fontSize = 16.sp, lineHeight = 20.sp,
                            fontWeight = FontWeight.Bold)
                    }
                }) { entry ->
                val view = views[entry]
                if (view == null) ShareHint("Не удалось загрузить запись справочника.")
                else WeaponPanel(editor, derived, view, sources[entry.text("uid")].orEmpty())
            }
        }
        if (editor.owner && sheet.sourceVersionId != null) ShareSecondaryButton({ adding = true }, Modifier.fillMaxWidth(),
            enabled = editor.enabled) {
            Icon(painterResource(Res.drawable.lucide_plus), null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Добавить оружие")
        }
        if (adding) NewAttack(editor) { adding = false }
        val bludgeoning = derived.metadata.suggests["12"].orEmpty().find { it.value.equals("Дробящий", ignoreCase = true) }
        SectionHeading("БАЗОВЫЕ АТАКИ",PresetAction.entries.size)
        ShareRoughList(PresetAction.entries, { it.name }, bleed = bleed, texture = texture, preview = {}) { kind ->
            val info = remember(derived,kind) { presetAction(derived,kind) }
            var options by remember { mutableStateOf(false) }
            val simple = kind == PresetAction.Unarmed
            RollTile(
                selected = options || editor.rolls.offer?.request == info.attack, title = kind.title, image = derived.items[kind.art]?.iconImageUrl, proficient = simple,
                subtitle = "",
                attack = attackLines(info.attack, presetAttackSources(info), derived.attackDice(info.attack)),
                damageTint = colorFromHex(bludgeoning?.color.orEmpty(), Share.colors.secondary),
                damage = { WeaponFormula(presetDamageSources(info), Share.colors.warning, "Дробящий", bludgeoning?.color.orEmpty()) },
                enabled = !editor.rolls.pending && !editor.rolls.busy,
                bottomInset = if (lastRow) 16.dp else 0.dp,
                menu = { editor.rolls.prompt(info.attack) },
                hit = { editor.rolls.prompt(info.attack) }, damageRoll = { options = true },
            )
            if (options) {
                var critical by remember { mutableStateOf(false) }
                val detail = presetAction(derived,kind,critical)
                FormDialog(onDismissRequest = { options = false },title = { ShareHeading("Урон · " + kind.title) },
                    scrollable = true, text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        WeaponFormula(presetDamageSources(detail), Share.colors.warning, "Дробящий", bludgeoning?.color.orEmpty())
                        if (!simple) RollOption("Критическое", critical, Res.drawable.lucide_zap) { critical = !critical }
                        else ShareValueRow("Итого", detail.damage.formula.orEmpty())
                    } },confirmButton = { ShareButton({
                        options = false
                        editor.rolls.result = formulaCard(detail.damage,rollSheet(detail.damage,derived))
                    }) { Text("Бросить") } },
                    dismissButton = { ShareTextButton({ options = false }) { Text("Отмена") } })
            }
        }
    }
}

internal fun presetAttackSources(info: PresetRolls) = buildList {
    add(FormulaSource("Сила", signed(info.strength)))
    if (info.proficiency != 0) add(FormulaSource("Владение", signed(info.proficiency)))
}

private fun presetDamageSources(info: PresetRolls) = buildList {
    add(FormulaSource("Основа", info.die))
    if (info.strength != 0) add(FormulaSource("Сила", signed(info.strength)))
    if (info.effect != 0) add(FormulaSource("Эффекты", signed(info.effect)))
}

@Composable
private fun WeaponBadge(text: String, icon: DrawableResource, tint: Color) {
    Row(Modifier.background(tint.copy(alpha = .11f), MaterialTheme.shapes.extraSmall)
        .padding(horizontal = 5.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(painterResource(icon), null, Modifier.size(12.dp), tint = tint)
        Text(text, fontSize = 11.sp, lineHeight = 14.sp, color = tint, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ShareRoughRow.RollTile(
    title: String, image: String?, proficient: Boolean, subtitle: String,
    attack: List<FormulaSource>, damageTint: Color, damage: @Composable () -> Unit, enabled: Boolean,
    menu: () -> Unit, hit: () -> Unit, damageRoll: () -> Unit,
    selected: Boolean, note: String = "",
    magicBonus: Int = 0, status: String = "", inactive: Boolean = false,
    topInset: Dp = 0.dp, bottomInset: Dp = 0.dp, hasSpecialDamage: Boolean = false,
    properties: @Composable () -> Unit = {},
    mechanics: @Composable ColumnScope.() -> Unit = {},
) {
    val narrow = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() < 360.dp }
    Expandable(selected, PaddingValues(
        start = if (column == 0) 8.dp else 20.dp,
        end = if (column == columns - 1) 8.dp else 20.dp,
        top = (if (firstRow) 10.dp else 28.dp) + topInset, bottom = 28.dp + bottomInset,
    ), header = { collapsed, toggle ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).then(dragHandle).clickable(interactionSource = interaction,
                indication = null, onClickLabel = "Открыть действия", onClick = menu),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (narrow) 5.dp else 10.dp)) {
                if (!image.isNullOrBlank()) Artwork(image, title, Modifier.size(if (narrow) 42.dp else 58.dp), handbook = true, fit = true)
                else Icon(painterResource(if (status.isNotBlank() || magicBonus != 0) Res.drawable.lucide_sparkles
                    else Res.drawable.lucide_swords), null, Modifier.size(38.dp), tint = Share.colors.highlight)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val highlight = Share.colors.highlight
                    ShareTitle(buildAnnotatedString {
                        append(title)
                        if (magicBonus != 0) withStyle(SpanStyle(color = highlight)) {
                            append("\u00a0" + signed(magicBonus))
                        }
                    }, fontSize = if (narrow) 16.sp else 18.sp, lineHeight = if (narrow) 20.sp else 22.sp,
                        fontWeight = FontWeight.Bold)
                    if (!collapsed && subtitle.isNotBlank()) ShareHint(subtitle)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (status.isNotBlank()) WeaponBadge(status,
                            if (status == "Настроено") Res.drawable.lucide_link else Res.drawable.lucide_sparkles,
                            if (inactive) Share.colors.warning else highlight)
                        if (proficient) WeaponBadge("Владение", Res.drawable.lucide_circle_check, Share.colors.success)
                        else if (status.isBlank()) WeaponBadge("Без владения", Res.drawable.lucide_circle_off, Share.colors.muted)
                    }
                }
                Icon(painterResource(Res.drawable.lucide_ellipsis), null, Modifier.size(18.dp), tint = Share.colors.muted)
            }
            ShareIconButton(toggle) {
                val angle by animateFloatAsState(if (collapsed) 90f else -90f)
                Icon(painterResource(Res.drawable.lucide_chevron_right),
                    if (collapsed) "Развернуть" else "Свернуть", Modifier.size(24.dp).rotate(angle), tint = Share.colors.secondary)
            }
        }
    }) {
        properties()
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            val stacked = maxWidth < 448.dp || hasSpecialDamage
            @Composable fun cell(check: Boolean, modifier: Modifier) {
                WeaponRollLine(
                    modifier = modifier,
                    label = if (check) "Атака" else "Урон",
                    icon = if (check) Res.drawable.roll_attack else Res.drawable.roll_damage,
                    tint = if (check) Share.colors.highlight else damageTint,
                    enabled = enabled,
                    onClick = if (check) hit else damageRoll,
                ) {
                    if (check) WeaponFormula(attack, Share.colors.highlight) else damage()
                }
            }
            if (!stacked) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                cell(true, Modifier.weight(1f).fillMaxHeight())
                cell(false, Modifier.weight(1f).fillMaxHeight())
            } else Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                cell(true, Modifier.fillMaxWidth())
                cell(false, Modifier.fillMaxWidth())
            }
        }
        mechanics()
        if (note.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            RichDescription(note)
        }
    }
}

internal fun weaponOrderPatch(order: List<String>, uid: String, destination: Int): SheetPatch {
    require(destination in order.indices && uid in order)
    val next = order.toMutableList()
    next.remove(uid)
    next.add(destination, uid)
    return SheetPatch("order", sheetPath("values", "weapon"), JsonArray(next.map(::JsonPrimitive)), idField = "uid")
}

@Composable
private fun ShareRoughRow.WeaponPanel(editor: SheetEditor, derived: DndDerivedValues, view: WeaponReadout,
    resources: List<ResourceControl>) {
    val uid = view.entry.text("uid")
    var panel by remember { mutableStateOf("") }
    val request = remember(derived, view) {
        runCatching { weaponAttackRequest(editor.sheet, uid, WeaponRollOptions(), derived.items, derived.metadata) }.getOrNull()
    }
    val magic = magicSource(view.entry, derived.items)
    val params = view.entry["params"].objectValue()
    val lost = params["magic"].objectValue()["lost"] == JsonPrimitive(true)
    val expired = params["creation"].objectValue()["expired"] == JsonPrimitive(true)
    val attuned = params["magic"].objectValue()["attuned"] == JsonPrimitive(true)
    val active = magic != null && magicActive(magic, view.entry, true, editor.sheet)
    val uses = remember(derived, uid, expired) {
        if (expired || uid.isBlank()) emptyList() else {
            val available = weaponUseRules(editor.sheet, uid, derived.items)
            val ongoing = weaponUseState(editor.sheet, uid).takeIf { it.text("status") == "active" }
            if (ongoing == null) available
            else listOf(WeaponUseRule(ongoing, null, null)) + available.filterNot { it.rule.text("key") == ongoing.text("key") }
        }
    }
    val status = when {
        expired -> "Срок истёк"
        lost -> "Магия утрачена"
        magic == null -> ""
        magic.data.text("attunement") != "none" && !attuned -> "Требуется настройка"
        !active -> "Свойства неактивны"
        attuned -> "Настроено"
        else -> "Магическое"
    }
    RollTile(
        view.item.name, view.item.iconImageUrl ?: derived.items[view.entry["item_id"].referenceId()]?.iconImageUrl, view.proficient,
        listOfNotNull(view.item.data.text("subtype").takeIf { it.isNotBlank() && it != view.item.name },
            view.range.takeIf { it.isNotBlank() }?.let { "$it фт" }).joinToString(" · "),
        request?.let { attackLines(it, view.attackSources, derived.attackDice(it)) } ?: view.attackSources,
        colorFromHex(view.parts.firstOrNull { it.typeId != null || it.type.isNotBlank() }?.color.orEmpty(), Share.colors.secondary),
        { WeaponDamageFormula(view) },
        !expired && !editor.rolls.pending && !editor.rolls.busy && uid.isNotBlank(),
        { panel = "details" },{ request?.let { editor.rolls.prompt(it) } },{ panel = "damage" },
        selected = panel.isNotEmpty() || (uid.isNotBlank() && editor.rolls.offer?.request?.targetUid == uid),
        note = view.entry.text("desc"),
        magicBonus = view.magicBonus, status = status, inactive = !active,
        topInset = if (firstRow) 16.dp else 0.dp,
        hasSpecialDamage = uses.any { use -> use.rule["steps"].arrayValue().any { it.objectValue().text("kind") == "damage" } },
        properties = { WeaponProperties(view, derived) },
        mechanics = {
            if (!expired) WeaponMechanics(editor, derived, view, magic ?: view.item, resources, active, uses)
        },
    )
    when (panel) {
        "details" -> AttackSettings(editor,derived,view) { panel = "" }
        "damage" -> AttackOptions(editor, derived, view, true, close = { panel = "" })
    }
}

@Composable
private fun NewAttack(editor: SheetEditor,close: () -> Unit) {
    val sheet = editor.sheet
    val space = LocalSpace.current
    val options = rememberRequest(sheet.sourceVersionId) {
        val ctx = GameContext(sheet.sourceId,sheet.sourceName,requireNotNull(sheet.sourceVersionId),sheet.sourceVersion)
        val offline = space.catalogue.offline(ctx.sourceId)
        val stock = offline?.filter(ctx.sourceVersionId,null,"") ?: space.catalogue.families(ctx,setOf(1L,19L))
        stock.filter { (it.typeId==1L || MagicEquipmentKind.Weapon in magicBaseKinds(it)) &&
            !it.hidden && contentSourceEligible(it,
            sheet.data["settings"].objectValue()["contentSources"].objectValue()) }.sortedBy { it.name }
    }
    var search by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<CatalogueItem?>(null) }
    var details by remember(selected) { mutableStateOf(false) }
    val gear=selected?.takeIf { it.typeId==19L }
    if (details && gear!=null) {
        MagicItemForm(editor,gear,null,{ details=false }) { configured ->
            editor.checked(close,gear) { listOf(sheet.addMagicAttack(configured,gear)) }
        }
        return
    }
    FormDialog(onDismissRequest = close,title = { ShareHeading("Добавить оружие") },text = {
        Loaded(options) { rows ->
            if (rows.isEmpty()) ShareHint("Нет записей для этой редакции и набора книг.")
            else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SearchField(search, "Найти оружие") { search = it }
                val filtered = rows.filter { it.name.contains(search.trim(), true) || it.nameEn.orEmpty().contains(search.trim(), true) }
                if (filtered.isEmpty()) ShareHint("Ничего не найдено")
                androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(filtered.size, key = { filtered[it].id }) { index ->
                        val item = filtered[index]
                        ShareTile(Modifier.fillMaxWidth(), selected = selected?.id == item.id,
                            color = Share.colors.raised, onClick = { selected = item }, padding = PaddingValues(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Artwork(item.iconImageUrl, item.name, Modifier.size(38.dp), handbook = true, fit = true)
                                ShareTitle(item.name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                                if (item.id == selected?.id) Icon(painterResource(Res.drawable.lucide_circle_check), "Выбрано",
                                    Modifier.size(19.dp), tint = Share.colors.highlight)
                            }
                        }
                    }
                }
            }
        }
    },confirmButton = { ShareButton({
        if (gear!=null) details=true else editor.checked(close) { listOf(sheet.addAttack(requireNotNull(selected))) }
    },enabled = selected != null && editor.enabled) { Text(if (gear==null) "Добавить" else "Далее") } },
        dismissButton = { ShareTextButton(close) { Text("Отмена") } })
}
