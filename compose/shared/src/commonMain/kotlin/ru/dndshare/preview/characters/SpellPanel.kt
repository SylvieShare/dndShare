package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun SpellPanel(
    page: SpellPage,readout: SpellReadout,held: JsonObject?,unprepared: Boolean,editable: Boolean,
    remove: () -> Unit,replace: () -> Unit,canPrepare: Boolean,metric: String,close: () -> Unit,
) {
    val item = readout.item
    val level = item.data["lvl"].number()
    val key = readout.reference.text("key")
    val slots = spellSlotOptions(page.sheet,item,readout.reference)
    var circle by remember { mutableIntStateOf(slots.firstOrNull()?.get("level").number(level)) }
    val managed = level > 0 && readout.reference["slotless"] != JsonPrimitive(true)
    var selected by remember(key, metric) { mutableStateOf(metric) }
    val heldCast=held?.text("id")
    var applying by remember(key,heldCast) { mutableStateOf(false) }
    var confirm by remember(key,heldCast) { mutableStateOf(false) }
    val sequence=page.inSession && hasSpellSequence(item.data["damage"].objectValue())
    if (selected != "show") {
        val option = spellRuleOptions(item).firstOrNull { it.key == selected }
        if (option != null) {
            val chained = sequence && option.key == "damage"
            SpellRollDialog(page.derived, readout, option, unprepared, !chained, initialCircle = circle,
                close = close, feedback = {
                    if (chained) ShareHint("Цель и урон этой атаки определяются в хронике сессии.")
                }) { request ->
                    page.editor.rolls.result = formulaCard(request, rollSheet(request, page.derived), held)
                    close()
                }
        }
        return
    }
    val rules = spellRuleOptions(item).filter { it.kind != "save" && !(sequence && it.key == "damage") }
    val notices=spellSaveNotices(readout,held)
    val hit = item.data["damage"].objectValue()
    val attacks = hit["range_attack"] == JsonPrimitive(true)
    val blocked = remember(page.derived) { spellCastingBlocked(page.sheet,page.derived.items,page.derived.metadata) }
    val active = held?.text("spellId") == item.id.toString()
    val concentrate = item.data["concentration"] == JsonPrimitive(true)
    val owner = page.editor.owner
    val available = !blocked && !unprepared
    val busy = page.action.busy
    val nav = LocalNav.current
    var details by remember(key) { mutableStateOf(false) }
    if (details) {
        val info = remember(item) { spellPresentation(item.data) }
        FormDialog({ details = false }, scrollable = true, title = { ShareHeading(item.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((title, value) in info.parameters) ShareValueRow(title, value)
                    if (info.condition.isNotBlank()) ShareHint(info.condition)
                    if (info.material.isNotBlank()) ShareHint("Материальный компонент · " + info.material)
                    if (info.description.isNotBlank()) {
                        val context = remember(readout, page.derived) { readout.descriptionContext(page.derived) }
                        RichDescription(info.description, context,item)
                    }
                }
            },
            confirmButton = { ShareTextButton({
                close()
                nav.go(itemAddress(item.id, page.sheet.sourceVersionId))
            }) { Text("В справочник") } },
            dismissButton = { ShareTextButton({ details = false }) { Text("Назад") } })
        return
    }
    val combat = LocalCombat.current
    val grant = combat.grant(key)
    val sourceName = grant?.let(combat::sourceLabel).orEmpty()
    if (!applying && !confirm) SheetMenu(item.name, item.iconImageUrl, Res.drawable.lucide_wand_sparkles,
        { if (!busy) close() }, sourceName.ifBlank { item.nameEn }, openDescription = { details = true }) {
        if (page.editor.canEdit && canPrepare) {
            SheetCommand(if (unprepared) "Подготовить" else "Снять подготовку",
                Res.drawable.lucide_bookmark_check, page.editor.enabled) {
                page.editor.checked(close) {
                    listOf(spellPreparationPatch(page.sheet, key, unprepared, page.derived.items))
                }
            }
        }
        if (unprepared) SheetMenuHint("Подготовьте заклинание в книге, чтобы применить его.")
        if (blocked) SheetMenuHint("Действующий эффект или доспех препятствует сотворению.")
        if (available) {
            val charge = grant?.let(combat::charge)
            if (charge != null && owner) {
                val pool = charge.resource
                val word = when {
                    charge.cost % 100 in 11..14 -> "зарядов"
                    charge.cost % 10 == 1 -> "заряд"
                    charge.cost % 10 in 2..4 -> "заряда"
                    else -> "зарядов"
                }
                val label = if (charge.cost == 1) "Потратить заряд" else "Потратить ${charge.cost} $word"
                SheetCommand(label, Res.drawable.lucide_zap, page.editor.enabled && charge.available,
                    value = "${pool.value} / ${pool.total}") {
                    page.editor.changeResource(pool,pool.value-charge.cost,page.derived.items,close)
                }
                if (!charge.available) SheetMenuHint("Недостаточно зарядов · нужно ${charge.cost}")
            }
            if (managed || owner) ShareMenuDivider()
            if (managed) {
                val levels = (listOf(level) + slots.map { it["level"].number() }).distinct().sorted()
                if (levels.size > 1) FlowRow(Modifier.padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (n in levels) ShareChip(n == circle, { circle = n }) { Text("$n круг") }
                }
                val matching = slots.filter { it["level"].number() == circle }
                if (matching.isEmpty()) SheetMenuHint("Нет свободных ячеек · $circle круг")
                if (owner) for (slot in matching) {
                    val pool = slot.text("pool")
                    val rest = if (pool == "short_rest") "короткий отдых" else "долгий отдых"
                    val total = slot["total"].number()
                    val used = slot["used"].number()
                    SheetCommand(if (matching.size > 1) "Потратить · $rest" else "Потратить ячейку",
                        Res.drawable.lucide_sparkles, page.enabled, value = "${total - used} / $total") {
                        page.editor.changeSlot(pool,circle,used+1,close)
                    }
                }
            }
            if (owner) {
                val canApply = spellTargetPolicy(item, circle).applicable
                val creation = item.data["item_creation"].arrayValue().isNotEmpty()
                SheetCommand(when {
                    canApply -> "Использовать на…"
                    creation -> "Создать предметы"
                    else -> "Отметить применение"
                }, if (canApply) Res.drawable.lucide_user_round_plus else Res.drawable.lucide_wand_sparkles, page.enabled) {
                    applying = true
                }
                if (concentrate && !active) SheetCommand("Начать концентрацию",
                    Res.drawable.lucide_wand_sparkles, page.enabled) { confirm = true }
                if (active) SheetMenuHint("Поддерживается концентрация.")
            }
            if (attacks || notices.isNotEmpty() || rules.isNotEmpty() || sequence) {
                ShareMenuDivider()
                ShareMenuLabel("Броски без расхода ячейки")
                if (attacks) SheetCommand("Атака", Res.drawable.roll_attack,
                    !page.editor.rolls.pending && !page.editor.rolls.busy, value = signed(readout.attack),
                    rollTint = Share.colors.highlight) {
                    page.editor.rolls.promptSpellAttack(readout, unprepared, circle)
                    close()
                }
                for (notice in notices) SheetCommand(notice.label, Res.drawable.lucide_shield,
                    owner && page.enabled, value = "СЛ " + notice.dc) {
                    page.editor.rolls.notice = SaveAnnouncement(notice)
                    close()
                }
                for (rule in rules) {
                    val icon = when {
                        rule.kind == "damage" -> Res.drawable.roll_damage
                        rule.rule.text("kind") == "temporary_hp" -> Res.drawable.lucide_shield_plus
                        rule.kind == "heal" -> Res.drawable.lucide_heart_plus
                        else -> Res.drawable.lucide_dices
                    }
                    val tint = if (rule.kind == "damage") spellRollTint(rule.rule, page.derived.metadata) else null
                    SheetCommand(rule.label, icon, rollTint = tint) { selected = rule.key }
                }
                if (sequence) SheetMenuHint("Цель и урон этой атаки определяются в хронике сессии.")
            }
        }
        if (editable && owner) {
            ShareMenuDivider()
            SheetCommand("Заменить", Res.drawable.lucide_refresh_cw, page.editor.enabled, action = replace)
            SheetRemove("Убрать из книги", page.editor.enabled, remove)
        }
        Feedback(page.action)
    }
    if (confirm) ShareDialog(onDismissRequest = { confirm = false },title = { ShareHeading("Начать концентрацию?") },
        text = { Text(if (held.isNullOrEmpty()) item.name else "Текущая концентрация и связанные эффекты будут прекращены.") },
        confirmButton = { ShareButton({
            confirm = false
            page.perform(close) { page.api.concentrate(page.id,page.sheet,spellId = item.id) }
        },enabled = page.enabled) { Text("Начать") } },
        dismissButton = { ShareTextButton({ confirm = false }) { Text("Отмена") } })
    if (applying) CastPanel(page,readout,circle,slots,held,{ applying = false },close)
}
