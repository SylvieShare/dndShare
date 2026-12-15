package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun SpellPanel(
    page: SpellPage,readout: SpellReadout,held: JsonObject?,unprepared: Boolean,editable: Boolean,
    remove: () -> Unit,replace: () -> Unit,close: () -> Unit,
) {
    val item = readout.item
    val level = item.data["lvl"].number()
    val key = readout.reference.text("key")
    val slots = spellSlotOptions(page.sheet,item,readout.reference)
    var circle by remember { mutableIntStateOf(slots.firstOrNull()?.get("level").number(level)) }
    val managed = level > 0 && readout.reference["slotless"] != JsonPrimitive(true)
    var critical by remember { mutableStateOf(false) }
    var damage by remember { mutableStateOf<Long?>(null) }
    var applying by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val sequence=page.inSession && hasSpellSequence(item.data["damage"].objectValue())
    val rules=spellRuleOptions(item).filterNot { it.kind=="save" || sequence && it.key=="damage" }
    val notices=spellSaveNotices(readout,held)
    val hit = item.data["damage"].objectValue()
    val choices = (rules.map { it.rule }+hit).flatMap { it["type_choices"].arrayValue() }.mapNotNull { it.referenceId() }.distinct()
    val attacks = hit["range_attack"] == JsonPrimitive(true)
    val blocked = spellCastingBlocked(page.sheet,page.derived.items,page.derived.metadata)
    val active = held?.text("spellId") == item.id.toString()
    val concentrate = item.data["concentration"] == JsonPrimitive(true)
    val owner = page.editor.owner
    val available = !blocked && !unprepared
    val busy = page.action.busy
    val nav = LocalNav.current
    fun plan(option: SpellRuleOption?) = runCatching {
        val options = SpellRollOptions(kind = option?.kind ?: "attack",optionKey = option?.key ?: "damage",
            castLevel = circle,critical = critical,damageType = damage)
        spellRollRequest(page.sheet,readout,options,page.derived.items,page.derived.metadata)
    }
    fun roll(request: SheetRollRequest) {
        if (request.formula == null) page.editor.rolls.prompt(request)
        else page.editor.rolls.result = formulaCard(request,rollSheet(request,page.derived),held)
        close()
    }
    ActionMenu(onDismissRequest = { if (!busy) close() },title = { ShareHeading(item.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (item.nameEn != null) ShareHint(item.nameEn.orEmpty())
                if (unprepared) ShareHint("Подготовьте заклинание в книге, чтобы применить его.")
                if (blocked) ShareHint("Действующий эффект или доспех препятствует сотворению.")
                if (managed) {
                    SectionHeading("Круг применения",circle)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val levels = slots.map { it["level"].number() }.distinct()
                        for (n in level..9) ShareChip(n == circle,{ circle = n },enabled = n == level || n in levels) { Text(n.toString()) }
                    }
                    val remaining = slots.filter { it["level"].number() == circle }.sumOf { it["total"].number()-it["used"].number() }
                    ShareHint("Свободных ячеек · $remaining")
                }
                if (owner && available) {
                    ShareButton({ applying = true },enabled = page.enabled) { Text("Использовать на…") }
                    if (concentrate && !active) ShareSecondaryButton({ confirm = true },enabled = page.enabled) { Text("Начать концентрацию") }
                    if (active) ShareHint("Поддерживается концентрация.")
                }
                if (available && notices.isNotEmpty()) {
                    for (notice in notices) ShareValueRow(notice.label,"Сл "+notice.dc,filled=true,
                        onClick=if (!owner || !page.enabled) null else ({
                            page.editor.rolls.notice=SaveAnnouncement(notice)
                            close()
                        }))
                }
                if (available && (attacks || rules.isNotEmpty())) {
                    HorizontalDivider(color = Share.colors.border)
                    ShareHint("Эти броски сами по себе не расходуют ячейку.")
                    if (choices.size > 1) {
                        val labels = page.derived.metadata.suggests["12"].orEmpty().associate { it.id to it.value }
                        ChooseRow("Тип урона",choices.map { it.toString() to (labels[it] ?: "Тип №$it") },
                            listOfNotNull(damage?.toString())) { damage = it.toLong() }
                    }
                    if (sequence) ShareHint("Цель и урон этой атаки определяются в хронике сессии.")
                    if (attacks) {
                        val attack = plan(null)
                        if (attack.isSuccess) ShareValueRow("Атака",signed(readout.attack),filled = true,
                            onClick = { roll(attack.getOrThrow()) })
                        else ShareHint(attack.exceptionOrNull()?.message.orEmpty())
                    }
                    if (rules.any { it.kind == "damage" }) ShareValueRow("Критическое попадание",if (critical) "Да" else "Нет",
                        onClick = { critical = !critical })
                    for (rule in rules) {
                        val intent = plan(rule)
                        val request = intent.getOrNull()
                        if (request != null) {
                            ShareValueRow(rule.label,request.formula.orEmpty(),filled = true,onClick = { roll(request) })
                            request.eventData["savingThrow"]?.objectValue()?.let { save ->
                                ShareHint("Сложность спасброска · " + save.text("dc"))
                            }
                        } else ShareHint(intent.exceptionOrNull()?.message.orEmpty())
                    }
                }
                val info=remember(item) { spellPresentation(item.data) }
                for ((title,value) in info.parameters) ShareValueRow(title,value)
                if (info.condition.isNotBlank()) ShareHint(info.condition)
                if (info.material.isNotBlank()) ShareHint("Материальный компонент · "+info.material)
                val desc=info.description
                if (desc.isNotBlank()) {
                    val context = remember(readout,page.derived) { readout.descriptionContext(page.derived) }
                    RichDescription(desc,context)
                }
                ShareTextButton({ close(); nav.go(itemAddress(item.id,page.sheet.sourceVersionId)) }) { Text("Открыть в справочнике") }
                if (editable && owner) {
                    ShareTextButton(replace,enabled = page.editor.enabled) { Text("Заменить") }
                    ShareTextButton(remove,enabled = page.editor.enabled) { Text("Убрать из книги",color = Share.colors.danger) }
                }
                Feedback(page.action)
            }
        },
        confirmButton = { ShareTextButton(close,enabled = !busy) { Text("Закрыть") } })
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
    val cost = slots.firstOrNull { it["level"].number() == level }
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
            if (spend && cost != null) ShareHint(if (cost.text("pool") == "short_rest") "Короткий отдых" else "Длительный отдых")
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
