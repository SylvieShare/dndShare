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
    var applying by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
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
                        RichDescription(info.description, context)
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
    if (!applying && !confirm) SheetMenu(item.name, item.iconImageUrl, Res.drawable.lucide_wand_sparkles,
        { if (!busy) close() }, item.nameEn, openDescription = { details = true }) {
        if (owner && canPrepare) {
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
            val grant = LocalCombat.current.spells.find { it.ref.text("key") == key && it.tab == null }
            val charge = grant?.let { LocalCombat.current.charge(it) }
            if (grant != null && charge != null && owner) {
                val cost = LocalCombat.current.sourceAction(grant)?.definition?.get("resource_cost").number(1).coerceAtLeast(1)
                SheetCommand("Потратить заряд", Res.drawable.lucide_zap, page.editor.enabled && charge.value >= cost,
                    value = "${charge.value} / ${charge.total}") {
                    page.editor.checked(close) {
                        resourceChangePatches(page.sheet, charge, charge.value - cost, page.derived.items)
                    }
                }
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
                        page.editor.checked(close) { listOf(spellSlotUsedPatch(page.sheet, pool, circle, used + 1)) }
                    }
                }
            }
            if (owner) {
                SheetCommand("Использовать на…", Res.drawable.lucide_user_round_plus, page.enabled) { applying = true }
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

@Composable
private fun CastPanel(
    page: SpellPage,readout: SpellReadout,level: Int,slots: List<JsonObject>,held: JsonObject?,
    back: () -> Unit,close: () -> Unit,
) {
    val space = LocalSpace.current
    val item = readout.item
    val source = readout.reference
    val eligible = slots.filter { it["level"].number() == level }
    var selectedPool by remember(level) { mutableStateOf("") }
    val cost = eligible.firstOrNull { it.text("pool") == selectedPool } ?: eligible.firstOrNull()
    val target = item.data["application_targets"].objectValue()
    val manualLevel = item.data["lvl"].number() > 0 && source["slotless"] != JsonPrimitive(true)
    val selfOnly = target["self_only"] == JsonPrimitive(true)
    val sessions = rememberRequest(page.id) { space.characters.sessions(page.id) }
    val list = sessions.value.orEmpty()
    var chosen by remember { mutableStateOf(page.editor.rolls.chosen) }
    val session = list.firstOrNull { it.uuid == chosen } ?: list.firstOrNull()
    val party = rememberRequest(session?.uuid) {
        if (session == null || selfOnly) emptyList() else space.sessions.get(session.uuid).participants
    }
    val options = spellApplicationOptions(item)
    val creations = item.data["item_creation"].arrayValue().map { it.jsonObject }
    var option by remember { mutableStateOf("") }
    var creation by remember { mutableStateOf("") }
    var spend by remember { mutableStateOf(manualLevel) }
    var recipients by remember(session?.uuid) { mutableStateOf(emptyList<String>()) }
    var dm by remember(session?.uuid) { mutableIntStateOf(0) }
    val fields = buildJsonObject {
        put("entryKey",source.text("key"));put("castLevel",level)
        put("pool",cost?.text("pool") ?: "long_rest");put("spendSlot",spend)
        put("targets",JsonArray(recipients.map(::JsonPrimitive)));put("dmCount",dm)
        put("optionKey",option); put("creationKey",creation);put("createAll",true)
    }
    val check = runCatching { spellCastIntent(page.sheet,fields,page.derived.items,session?.uuid,page.derived.metadata) }
    val busy = page.action.busy
    fun recipient(key: String) {
        recipients = if (key in recipients) recipients-key else recipients+key
    }
    ShareDialog(onDismissRequest = { if (!busy) back() },title = { ShareHeading("Применить · " + item.name) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (manualLevel) ShareValueRow("Потратить ячейку · $level",if (spend) "Да" else "Нет",onClick = { spend = !spend })
            if (spend && eligible.size > 1) ChooseRow("Источник ячейки", eligible.map {
                val pool = it.text("pool")
                pool to if (pool == "short_rest") "Короткий отдых" else "Долгий отдых"
            }, listOfNotNull(cost?.text("pool"))) { selectedPool = it }
            else if (spend && cost != null) ShareHint(if (cost.text("pool") == "short_rest") "Короткий отдых" else "Длительный отдых")
            if (item.data["concentration"] == JsonPrimitive(true) && !held.isNullOrEmpty())
                ShareHint("При новой концентрации прежние эффекты будут прекращены.")
            if (list.size > 1) ChooseRow("Сессия",list.map { it.uuid to it.name },listOfNotNull(session?.uuid)) { chosen = it }
            if (creations.isNotEmpty()) ChooseRow("Создание предметов",listOf("" to "Без создания") + creations.map {
                it.text("key") to it.text("label").ifBlank { it.text("name").ifBlank { it.text("key") } }
            },listOf(creation)) { creation = it }
            if (creation.isEmpty()) {
                if (options.size > 1) ChooseRow("Эффект",options.map { row ->
                    row.text("key") to row.text("label").ifBlank { row["effect"].objectValue().label().ifBlank { row.text("key") } }
                },listOf(option)) { option = it }
                ShareValueRow("На себя",if ("self" in recipients) "Выбрано" else "Выбрать",onClick = { recipient("self") })
                if (!selfOnly && session != null) {
                    Loaded(party) { rows ->
                        for (row in rows) {
                            val uuid = row.text("charUuid")
                            if (uuid == page.id || uuid.isBlank()) continue
                            val title = row.participantName()
                            ShareValueRow(title,if (uuid in recipients) "Выбрано" else "Выбрать",onClick = { recipient(uuid) })
                        }
                    }
                    Counter("Целей мастеру",dm,0..50) { dm = it }
                }
                if (recipients.isEmpty() && dm == 0) ShareHint("Без целей применение отмечается вручную.")
            } else ShareHint("Созданные предметы попадут в инвентарь.")
            if (check.isFailure) Text(check.exceptionOrNull()?.message ?: "Проверьте параметры.",color = Share.colors.danger)
            if (sessions.failure != null) ShareTextButton(sessions::retry) { Text("Обновить список сессий") }
            Feedback(page.action)
        } },
        confirmButton = { ShareButton({
            page.perform(close) { page.api.cast(page.id,page.derived,fields,session) }
        },enabled = page.enabled && check.isSuccess && !sessions.loading && sessions.failure == null,busy = busy) { Text("Применить") } },
        dismissButton = { ShareTextButton(back,enabled = !busy) { Text("Назад") } })
}
