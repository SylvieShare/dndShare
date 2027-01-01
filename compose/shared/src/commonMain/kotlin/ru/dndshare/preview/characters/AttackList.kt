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
    val combat=LocalCombat.current
    val entries=combat.weaponEntries
    var adding by remember { mutableStateOf(false) }
    val sources=combat.weaponResources
    val order = entries.map { it.text("uid") }
    val views = combat.weaponViews
    if (adding) NewAttack(editor) { adding = false }
    SheetListPage {
        ShareInteractionTheme(Share.interaction.copy(haptics = true)) {
            ShareLazyCardList(entries, { it.text("uid") },
                verticalPadding = 8.dp,
                footer = {
                    AttackFooter(editor, derived, entries.isNotEmpty()) { adding = true }
                },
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
    }
}

@Composable
private fun AttackFooter(editor: SheetEditor, derived: DndDerivedValues, hasWeapons: Boolean, add: () -> Unit) {
    val sheet = editor.sheet
    Column(Modifier.fillMaxWidth().padding(top = if (hasWeapons) 12.dp else 0.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (editor.canEdit && sheet.sourceVersionId != null) ShareSecondaryButton(add, Modifier.fillMaxWidth(),
            enabled = editor.enabled) {
            Icon(painterResource(Res.drawable.lucide_plus), null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Добавить оружие")
        }
        val bludgeoning = derived.metadata.suggests["12"].orEmpty().find { it.value.equals("Дробящий", ignoreCase = true) }
        SectionHeading("БАЗОВЫЕ АТАКИ",PresetAction.entries.size)
        ShareRoughList(PresetAction.entries, { it.name }, cards = true, preview = {}) { kind ->
            val info = remember(derived,kind) { presetAction(derived,kind) }
            var options by remember { mutableStateOf(false) }
            val simple = kind == PresetAction.Unarmed
            RollTile(
                selected = options || editor.rolls.offer?.request == info.attack, title = kind.title, image = derived.items[kind.art]?.iconImageUrl, proficient = simple,
                subtitle = "",
                attack = attackLines(info.attack, presetAttackSources(info), derived.attackDice(info.attack),
                    exhaustion = derived.d20Exhaustion(info.attack)),
                damageTint = colorFromHex(bludgeoning?.color.orEmpty(), Share.colors.secondary),
                damage = { WeaponFormula(presetDamageSources(info), Share.colors.warning, "Дробящий", bludgeoning?.color.orEmpty()) },
                enabled = !editor.rolls.pending && !editor.rolls.busy,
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

private val LocalWeaponSelection = staticCompositionLocalOf<MutableState<Boolean>?> { null }

@Composable
internal fun HighlightOpenWeapon() {
    val selection = LocalWeaponSelection.current ?: return
    DisposableEffect(selection) {
        selection.value = true
        onDispose { selection.value = false }
    }
}

@Composable
private fun ShareRoughRow.RollTile(
    title: String, image: String?, proficient: Boolean, subtitle: String,
    attack: List<FormulaSource>, damageTint: Color, damage: @Composable () -> Unit, enabled: Boolean,
    menu: () -> Unit, hit: () -> Unit, damageRoll: () -> Unit,
    selected: Boolean, note: String = "",
    magicBonus: Int = 0, status: String = "", inactive: Boolean = false,
    properties: @Composable () -> Unit = {},
    mechanics: @Composable ColumnScope.() -> Unit = {},
) {
    val narrow = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() < 360.dp }
    val desktop = LocalWindow.current == ShareWindow.Desktop
    val inset = if (desktop) 14.dp else 10.dp
    val detailOpen = remember { mutableStateOf(false) }
    Expandable(selected || detailOpen.value, PaddingValues(inset), header = { collapsed, toggle ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).then(dragHandle).clickable(interactionSource = interaction,
                indication = null, onClickLabel = "Открыть действия", onClick = menu),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (narrow) 5.dp else 10.dp)) {
                val artSize = when {
                    desktop -> 66.dp
                    narrow -> 42.dp
                    else -> 58.dp
                }
                if (!image.isNullOrBlank()) Artwork(image, title, Modifier.size(artSize), handbook = true, fit = true)
                else Icon(painterResource(if (status.isNotBlank() || magicBonus != 0) Res.drawable.lucide_sparkles
                    else Res.drawable.lucide_swords), null, Modifier.size(if (desktop) 48.dp else 38.dp), tint = Share.colors.highlight)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val highlight = Share.colors.highlight
                    ShareTitle(buildAnnotatedString {
                        append(title)
                        if (magicBonus != 0) withStyle(SpanStyle(color = highlight)) {
                            append("\u00a0" + signed(magicBonus))
                        }
                    }, fontSize = if (desktop) 21.sp else if (narrow) 16.sp else 18.sp,
                        lineHeight = if (desktop) 26.sp else if (narrow) 20.sp else 22.sp,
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
        CompositionLocalProvider(LocalWeaponSelection provides detailOpen) { properties() }
        Column(Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            WeaponRollLine(Modifier.fillMaxWidth(), "Атака", Res.drawable.roll_attack,
                Share.colors.highlight, enabled, hit) {
                WeaponFormula(attack, Share.colors.highlight)
            }
            WeaponRollLine(Modifier.fillMaxWidth(), "Урон", Res.drawable.roll_damage,
                damageTint, enabled, damageRoll) { damage() }
        }
        CompositionLocalProvider(LocalWeaponSelection provides detailOpen) { mechanics() }
        if (note.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            RichDescription(note)
        }
    }
}

internal fun weaponOrderPatch(order: List<String>, uid: String, destination: Int): SheetPatch {
    val next = reorderedKeys(order, uid, destination)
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
        request?.let { attackLines(it, view.attackSources, derived.attackDice(it),
            exhaustion = derived.d20Exhaustion(it)) } ?: view.attackSources,
        colorFromHex(view.parts.firstOrNull { it.typeId != null || it.type.isNotBlank() }?.color.orEmpty(), Share.colors.secondary),
        { WeaponDamageFormula(view) },
        !expired && !editor.rolls.pending && !editor.rolls.busy && uid.isNotBlank(),
        { panel = "details" },{ request?.let { editor.rolls.prompt(it) } },{ panel = "damage" },
        selected = panel.isNotEmpty() || (uid.isNotBlank() && editor.rolls.offer?.request?.targetUid == uid),
        note = view.entry.text("desc"),
        magicBonus = view.magicBonus, status = status, inactive = !active,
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
    var magic by remember { mutableStateOf<CatalogueItem?>(null) }
    LocalCataloguePicker.current(CataloguePick("Добавить оружие",sheet.catalogueContext(),{ listOf(1L,19L) },close,
        sources=sheet.catalogueSources(),enabled=editor.enabled,
        accept={ it.typeId==1L || it.typeId==19L && MagicEquipmentKind.Weapon in magicBaseKinds(it) },
        confirm={ if(it.typeId==19L) "Далее" else "Добавить" }) { item ->
        if (item.typeId==19L) magic=item else editor.checked(close) { listOf(sheet.addAttack(item)) }
    })
    val gear=magic
    if (gear!=null) {
        MagicItemForm(editor,gear,null,{ magic=null }) { configured ->
            editor.checked(close,gear) { listOf(sheet.addMagicAttack(configured,gear)) }
        }
    }
}
