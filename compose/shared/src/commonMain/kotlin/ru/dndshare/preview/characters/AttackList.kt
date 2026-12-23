package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.zIndex
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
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
    val order = entries.map { it.text("uid") }
    val sortable = editor.enabled && entries.size > 1 && order.none(String::isBlank) && order.distinct().size == entries.size
    val slots = remember(order) { mutableMapOf<String, Rect>() }
    var moving by remember(order) { mutableStateOf<String?>(null) }
    var delta by remember(order) { mutableStateOf(Offset.Zero) }
    var target by remember(order) { mutableStateOf<String?>(null) }
    val collapsed = remember(editor.id) { mutableStateMapOf<String, Boolean>() }
    val currentEditor by rememberUpdatedState(editor)
    WeaponGrid(entries, { it.text("uid") }, moving) { entry, seam ->
        val uid = entry.text("uid")
        val view = remember(entry,derived) { weaponReadout(sheet,entry,derived.items,derived.metadata) }
        if (view == null) ShareHint("Не удалось загрузить запись справочника.")
        else {
            val drag = if (!sortable) Modifier else Modifier.pointerInput(order, uid) {
                fun reset() { moving = null; target = null; delta = Offset.Zero }
                detectDragGesturesAfterLongPress(
                    onDragStart = { moving = uid },
                    onDragCancel = ::reset,
                    onDragEnd = {
                        val destination = target
                        reset()
                        if (destination != null && destination != uid) {
                            currentEditor.edit { listOf(weaponOrderPatch(order, uid, order.indexOf(destination))) }
                        }
                    },
                ) { change, distance ->
                    change.consume()
                    delta += distance
                    val point = slots[uid]?.center?.plus(delta)
                    target = slots.entries.firstOrNull { point != null && it.value.contains(point) }?.key
                }
            }
            val lifted = moving == uid
            Column(Modifier.fillMaxWidth().onGloballyPositioned { slots[uid] = it.boundsInRoot() }
                .graphicsLayer {
                    if (lifted) { translationX = delta.x; translationY = delta.y; alpha = .94f }
                }) {
                WeaponPanel(editor, derived, view, seam, lifted, target == uid, drag,
                    collapsed[uid] == true, sources[uid].orEmpty()) {
                    collapsed[uid] = it
                }
            }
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
    WeaponGrid(PresetAction.entries, { it.name }) { kind, seam ->
        val info = remember(derived,kind) { presetAction(derived,kind) }
        var options by remember { mutableStateOf(false) }
        val simple = kind == PresetAction.Unarmed
        RollTile(
            seam = seam, title = kind.title, image = derived.items[kind.art]?.iconImageUrl, proficient = simple,
            subtitle = "",
            attack = attackLines(info.attack, presetAttackSources(info), derived.attackDice(info.attack)),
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
private fun <T> WeaponGrid(
    rows: List<T>, identity: (T) -> String, moving: String? = null,
    content: @Composable (T, RowSeam) -> Unit,
) {
    if (rows.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 860.dp && rows.size > 1) 2 else 1
        val seams = remember(rows.size, columns) {
            val lastRow = rows.lastIndex / columns
            List(rows.size) { index -> RowSeam(index / columns, index % columns, columns, index / columns == lastRow) }
        }
        // Keep all slots under one parent so a dragged weapon can cross columns.
        Layout(content = {
            rows.forEachIndexed { index, entry ->
                val id = identity(entry)
                key(id.ifBlank { "slot-$index" }) {
                    val seam = seams[index]
                    Box(Modifier.zIndex(if (id == moving) 1f else 0f).rowDivider(seam)) {
                        content(entry, seam)
                    }
                }
            }
        }) { children, constraints ->
            val width = constraints.maxWidth / columns
            val cell = constraints.copy(minWidth = width, maxWidth = width, minHeight = 0)
            val places = children.map { it.measure(cell) }
            val offsets = IntArray(places.size)
            var height = 0
            for (first in places.indices step columns) {
                val end = minOf(first + columns, places.size)
                val rowHeight = (first until end).maxOf { places[it].height }
                for (index in first until end) {
                    offsets[index] = height
                    seams[index].rowHeight.intValue = rowHeight
                }
                height += rowHeight
            }
            layout(constraints.maxWidth, height) {
                places.forEachIndexed { index, place ->
                    place.placeRelative((index % columns) * width, offsets[index])
                }
            }
        }
    }
}

@Composable
private fun RollTile(
    seam: RowSeam, title: String, image: String?, proficient: Boolean, subtitle: String,
    attack: List<FormulaSource>, damage: @Composable () -> Unit, enabled: Boolean,
    menu: () -> Unit, hit: () -> Unit, damageRoll: () -> Unit,
    selected: Boolean = false, lifted: Boolean = false,
    drag: Modifier = Modifier, folded: Boolean? = null, toggle: ((Boolean) -> Unit)? = null, note: String = "",
    magicBonus: Int = 0, status: String = "", inactive: Boolean = false,
    properties: @Composable () -> Unit = {},
    mechanics: @Composable ColumnScope.() -> Unit = {},
) {
    var localFold by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val collapsed = folded ?: localFold
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    Column(Modifier.fillMaxWidth().rowHighlight(seam, selected || pressed, lifted)
        .padding(
            start = if (seam.column == 0) 8.dp else 20.dp,
            end = if (seam.column == seam.columns - 1) 8.dp else 20.dp,
            top = if (seam.topIsFirst) 10.dp else 22.dp,
            bottom = 22.dp,
        )) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).then(drag).clickable(interactionSource = interactions, indication = null, onClick = menu),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!image.isNullOrBlank()) Artwork(image, title, Modifier.size(58.dp), handbook = true, fit = true)
                else Icon(painterResource(if (status.isNotBlank() || magicBonus != 0) Res.drawable.lucide_sparkles
                    else Res.drawable.lucide_swords), null, Modifier.size(38.dp), tint = Share.colors.highlight)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(title, Modifier.weight(1f, fill = false), fontSize = 16.sp, lineHeight = 20.sp,
                            fontWeight = FontWeight.Bold)
                        if (magicBonus != 0) Text(signed(magicBonus), fontWeight = FontWeight.Bold, color = Share.colors.highlight)
                    }
                    if (!collapsed && subtitle.isNotBlank()) ShareHint(subtitle)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (status.isNotBlank()) Text(status, fontSize = 12.sp,
                            color = if (inactive) Share.colors.warning else Share.colors.highlight)
                        if (proficient) Text("Владение", fontSize = 12.sp, color = Share.colors.success)
                        else if (status.isBlank()) Text("Без владения", fontSize = 12.sp, color = Share.colors.muted)
                    }
                }
            }
            ShareIconButton({ if (toggle == null) localFold = !collapsed else toggle(!collapsed) }) {
                val angle by animateFloatAsState(if (collapsed) 90f else -90f)
                Icon(painterResource(Res.drawable.lucide_chevron_right),
                    if (collapsed) "Развернуть" else "Свернуть", Modifier.size(20.dp).rotate(angle), tint = Share.colors.secondary)
            }
        }
        androidx.compose.animation.AnimatedVisibility(!collapsed) {
            Column {
                properties()
                BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                    @Composable fun cell(check: Boolean, modifier: Modifier) {
                        Row(modifier.clip(MaterialTheme.shapes.medium).background(Share.colors.raised)
                            .clickable(enabled = enabled, onClick = if (check) hit else damageRoll)
                            .heightIn(min = 80.dp).padding(horizontal = 8.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            Column(Modifier.width(44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(painterResource(if (check) Res.drawable.lucide_crosshair else Res.drawable.lucide_swords),
                                    null, Modifier.size(30.dp), tint = Share.colors.secondary)
                                Text(if (check) "Атака" else "Урон", fontSize = 11.sp, color = Share.colors.secondary)
                            }
                            VerticalDivider(Modifier.height(42.dp), color = Share.colors.outline)
                            Box(Modifier.weight(1f)) {
                                if (check) WeaponFormula(attack, Share.colors.highlight) else damage()
                            }
                        }
                    }
                    if (maxWidth >= 448.dp) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        cell(true, Modifier.weight(1f).fillMaxHeight())
                        cell(false, Modifier.weight(1f).fillMaxHeight())
                    } else Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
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
private fun WeaponPanel(editor: SheetEditor, derived: DndDerivedValues, view: WeaponReadout,
    seam: RowSeam, lifted: Boolean, targeted: Boolean,
    drag: Modifier, folded: Boolean, resources: List<ResourceControl>, toggle: (Boolean) -> Unit) {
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
        seam, view.item.name, view.item.iconImageUrl ?: derived.items[view.entry["item_id"].referenceId()]?.iconImageUrl, view.proficient,
        listOfNotNull(view.item.data.text("subtype").takeIf { it.isNotBlank() && it != view.item.name },
            view.range.takeIf { it.isNotBlank() }?.let { "$it фт" }).joinToString(" · "),
        request?.let { attackLines(it, view.attackSources, derived.attackDice(it)) } ?: view.attackSources,
        { WeaponDamageFormula(view) },
        !expired && !editor.rolls.pending && !editor.rolls.busy && uid.isNotBlank(),
        { panel = "details" },{ request?.let { editor.rolls.prompt(it) } },{ panel = "damage" },
        selected = targeted || panel.isNotEmpty(), lifted = lifted,
        drag = if (expired) Modifier else drag, folded = folded, toggle = toggle, note = view.entry.text("desc"),
        magicBonus = view.magicBonus, status = status, inactive = !active,
        properties = { WeaponProperties(view, derived) },
        mechanics = {
            if (!expired) WeaponMechanics(editor, derived, view, magic ?: view.item, resources, active)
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
                                Text(item.name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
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
