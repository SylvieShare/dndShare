package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun CastPanel(
    page: SpellPage, readout: SpellReadout, initial: Int, slots: List<JsonObject>, held: JsonObject?,
    back: () -> Unit, close: () -> Unit,
) {
    val item = readout.item
    val source = readout.reference
    val base = item.data["lvl"].number()
    val managed = base > 0 && source["slotless"] != JsonPrimitive(true)
    var selection by remember(source, initial) { mutableStateOf(SpellSlotSelection.initial(initial,slots)) }
    val level = selection.level
    val eligible = slots.filter { it["level"].number() == level }
    val cost = selection.available(slots)
    var spend by remember(source) { mutableStateOf(managed && cost != null) }
    val missingSlot = spend && cost == null
    val policy = remember(item, level) { spellTargetPolicy(item, level) }
    val creations = item.data["item_creation"].arrayValue().filterIsInstance<JsonObject>()
    var creation by remember(item) {
        mutableStateOf(if (policy.applicable) "" else creations.firstOrNull()?.text("key").orEmpty())
    }
    val recipe = creations.find { it.text("key") == creation }
    val outputs = recipe?.get("outputs").arrayValue().filterIsInstance<JsonObject>()
    val maximum = outputs.singleOrNull()?.let { spellOutputLimit(it, base, level) } ?: 0
    val adjustable = maximum > 0 && recipe?.get("choose_count") == JsonPrimitive(true)
    var quantity by remember(recipe, maximum) { mutableStateOf(maximum.toString()) }
    val space = LocalSpace.current
    val references = remember(item, recipe, page.derived.items) {
        (outputs.mapNotNull { it["item"].referenceId() } + policy.options.mapNotNull(::statusEffectId))
            .filter { it > 0 && it !in page.derived.items }.toSet()
    }
    val linked = rememberRequest(space, references) { space.catalogue.itemsByIds(references) }
    fun lookup(id: Long?) = page.derived.items[id] ?: linked.value?.get(id)
    val options = policy.options
    var option by remember(options) { mutableStateOf(options.firstOrNull()?.text("key").orEmpty()) }
    var manual by remember(item) { mutableStateOf(!policy.applicable) }
    val automatic = recipe == null && !manual
    val levels = castCircles(base,slots,spend,manual && recipe == null)
    val condition = (recipe ?: options.find { automatic && it.text("key") == option })?.text("condition").orEmpty()
    val party = rememberApplicationParty(page.editor, automatic && !policy.selfOnly)
    val session = party.selected
    val room = party.view
    val others = automatic && !policy.selfOnly && room?.allowsApplications("spells") == true
    val players = if (others) room.applicationRecipients(page.id) else emptyMap()
    var confirmed by remember(condition, option, recipe, selection, spend, session?.uuid) { mutableStateOf(false) }
    var targets by remember(session?.uuid, automatic, policy.maximum) {
        mutableStateOf(if (automatic && policy.selfOnly) SpellTargets(listOf("self")) else SpellTargets())
    }
    val validParty = (targets.dm == 0 || others) && targets.selected.all { it == "self" || it in players }
    val fields = buildJsonObject {
        put("entryKey", source.text("key"))
        put("castLevel", level)
        put("pool", selection.pool.ifBlank { "long_rest" })
        put("spendSlot", spend)
        put("targets", JsonArray(targets.selected.map(::JsonPrimitive)))
        put("dmCount", targets.dm)
        put("manual", manual)
        put("optionKey", option)
        put("creationKey", creation)
        put("createAll", !adjustable)
        if (adjustable) put("createdCount", quantity.toIntOrNull() ?: 0)
        put("conditionsMet", confirmed)
    }
    val check = remember(page.derived, fields, session?.uuid) {
        runCatching { spellCastIntent(page.sheet, fields, page.derived.items, session?.uuid, page.derived.metadata) }
    }
    val busy = page.action.busy
    LaunchedEffect(busy, page.editor.rolls.applying) {
        if (!busy && page.editor.rolls.applying) close()
    }
    val ready = page.enabled && !missingSlot && check.isSuccess && validParty && !party.missing &&
        !party.memberships.loading && party.memberships.failure == null
    FormDialog({ if (!busy) back() }, scrollable = true, title = { ShareHeading(item.name) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (managed) {
                    if (levels.size > 1 || level !in levels && levels.isNotEmpty())
                        ChooseRow("Круг ячейки", levels.map { it.toString() to "$it круг" }, listOf(level.toString())) {
                            selection = SpellSlotSelection.initial(it.toInt(), slots)
                        }
                    CastSwitch("Потратить ячейку · $level круг", spend, !busy) { spend = it }
                    if (missingSlot) Text("Выбранная ячейка недоступна. Выберите другую или отключите расход.",
                        color = Share.colors.warning)
                    if (spend && (eligible.size > 1 || missingSlot && eligible.isNotEmpty())) ChooseRow("Источник ячейки", eligible.map {
                        val pool = it.text("pool")
                        pool to if (pool == "short_rest") "Короткий отдых" else "Долгий отдых"
                    }, listOfNotNull(cost?.text("pool"))) { selection = selection.copy(pool = it) }
                    if (spend && cost != null) {
                        val pool = if (selection.pool == "short_rest") "Короткий отдых" else "Долгий отдых"
                        val left = cost["total"].number() - cost["used"].number() - 1
                        ShareHint(if (eligible.size == 1) "$pool · останется $left" else "Останется ячеек · $left")
                    }
                } else if (base > 0) ShareHint("$level круг · без траты ячейки")
                if (item.data["concentration"] == JsonPrimitive(true) && !held.isNullOrEmpty())
                    ShareHint("Прежняя концентрация и связанные эффекты прекратятся.")
                ApplicationSessionChoice(party, busy)
                if (creations.isNotEmpty()) ChooseRow("Создание предметов", listOf("" to "Без создания") + creations.map {
                    it.text("key") to it.text("title").ifBlank { it.text("label").ifBlank { it.text("name").ifBlank { it.text("key") } } }
                }, listOf(creation)) { creation = it }
                if (recipe != null) {
                    for (output in outputs) {
                        val id = output["item"].referenceId()
                        val record = lookup(id)
                        val name = record?.name ?: output["item"].objectValue().text("name").ifBlank { "Предмет №$id" }
                        val amount = if (adjustable) quantity.toIntOrNull() else spellOutputLimit(output, base, level)
                        ShareValueRow(name, amount?.let { "× $it" } ?: "—", trailing = record?.iconImageUrl?.let { url ->
                            { Artwork(url, name, Modifier.size(30.dp), handbook = true, fit = true) }
                        })
                        (output["duration"] as? JsonObject)?.let { ShareHint(statusDurationLabel(it)) }
                    }
                    if (adjustable) ShareLabeledField(quantity, { quantity = it }, "Количество",
                        hint = "От 1 до $maximum", enabled = !busy, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    ShareHint("Предметы появятся в инвентаре.")
                } else if (policy.applicable) {
                    CastSwitch("Отметить вручную", manual, !busy) { manual = it }
                }
                if (automatic && options.isNotEmpty()) {
                    val names = options.map { row ->
                        val title = lookup(statusEffectId(row))?.name ?: row.text("label").ifBlank {
                            row["effect"].objectValue().label().ifBlank { row.text("key") }
                        }
                        row.text("key") to title
                    }
                    if (names.size > 1) ChooseRow("Эффект", names, listOf(option)) { option = it }
                    else ShareHint(names.single().second)
                }
                if (condition.isNotBlank()) {
                    RichDescription(condition)
                    CastSwitch("Условия выполнены", confirmed, !busy) { confirmed = it }
                }
                if (automatic) {
                    if (policy.healing) HealingPreview(page, readout, level)
                    val limit = policy.maximum
                    Kicker("Цели · ${targets.count} / ${if (others) limit else 1}")
                    fun toggle(key: String) { targets = targets.toggle(key, limit) }
                    CastTarget("На себя", "self" in targets.selected, !busy && targets.canSelect("self", limit)) { toggle("self") }
                    if (others) {
                        if (limit == 1) CastTarget("Мастер выберет цель", targets.dm == 1, !busy) {
                            targets = targets.forMaster(1 - targets.dm, limit)
                        } else Counter("Целей мастеру", targets.dm, 0..(limit - targets.selected.size)) {
                            targets = targets.forMaster(it, limit)
                        }
                        for ((uuid, person) in players) {
                            CastTarget(person.participantName(), uuid in targets.selected, !busy && targets.canSelect(uuid, limit), person) {
                                toggle(uuid)
                            }
                        }
                    } else if (!policy.selfOnly && room != null) ShareHint("Мастер отключил применение заклинаний на других участниках.")
                    if (!validParty) ShareTextButton({
                        targets = SpellTargets(targets.selected.filter { it == "self" || it in players }, if (others) targets.dm else 0)
                    }) { Text("Сбросить недоступные цели") }
                } else if (recipe == null) ShareHint("Ручная отметка не применяет эффекты к целям.")
                if (linked.failure != null) ShareTextButton(linked::retry) { Text("Обновить названия из справочника") }
                if (!missingSlot && check.isFailure && !(automatic && targets.count == 0) && (condition.isBlank() || confirmed))
                    Text(check.exceptionOrNull()?.message ?: "Проверьте параметры.", color = Share.colors.danger)
                Feedback(page.action)
            }
        },
        confirmButton = { ShareButton({
            page.perform(close) { page.api.cast(page.id, page.derived, fields, session, room) }
        }, enabled = ready, busy = busy) {
            Text(when {
                recipe != null -> "Создать"
                !automatic -> "Отметить"
                others && policy.maximum > 1 -> "Применить · ${targets.count}"
                else -> "Применить"
            })
        } },
        dismissButton = { ShareTextButton(back, enabled = !busy) { Text("Назад") } })
}

@Composable
private fun CastSwitch(label: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        ShareSwitch(checked, change, enabled = enabled)
    }
}

@Composable
private fun CastTarget(name: String, selected: Boolean, enabled: Boolean, person: JsonObject? = null, toggle: () -> Unit) {
    ShareTile(Modifier.fillMaxWidth(), selected = selected, enabled = enabled, onClick = toggle, padding = PaddingValues(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (person != null) CharacterFace(person.participantImage(), name, Modifier.size(28.dp))
            Text(name, Modifier.weight(1f), color = if (enabled) Share.colors.text else Share.colors.muted)
            ShareCheckbox(selected, null, enabled = enabled)
        }
    }
}

@Composable
private fun HealingPreview(page: SpellPage, spell: SpellReadout, level: Int) {
    val option = spellRuleOptions(spell.item).firstOrNull { it.key == "heal" } ?: return
    val terms = remember(spell, level, page.derived.metadata) {
        runCatching { spellRollTerms(spell, option, SpellRollOptions(kind = "heal", optionKey = option.key,
            castLevel = level), page.derived.metadata) }.getOrNull()
    }
    if (terms.isNullOrEmpty()) return
    Kicker(if (option.rule.text("kind") == "temporary_hp") "Временные хиты" else "Лечение")
    SpellFormula(terms, spell, option, level, page.sheet.highestSpellSlot(), page.derived.metadata)
}
