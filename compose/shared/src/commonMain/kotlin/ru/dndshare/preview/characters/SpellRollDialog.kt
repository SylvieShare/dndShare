package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.ChooseRow
import ru.dndshare.preview.FormDialog
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

/** Same editor surface and explicit confirmation as weapon rolls. */
@Composable
internal fun SpellRollDialog(
    derived: DndDerivedValues,
    spell: SpellReadout,
    rule: SpellRuleOption?,
    unprepared: Boolean,
    canRoll: Boolean,
    initialCircle: Int? = null,
    close: () -> Unit,
    feedback: @Composable () -> Unit = {},
    submit: (SheetRollRequest) -> Unit,
) {
    val item = spell.item
    val base = item.data["lvl"].number()
    val slots = remember(derived, spell) { spellSlotOptions(derived.sheet, item, spell.reference) }
    val start = initialCircle ?: slots.firstOrNull()?.get("level").number(base)
    var circle by remember(start) { mutableIntStateOf(start) }
    var mode by remember { mutableStateOf("auto") }
    var critical by remember { mutableStateOf(false) }
    var excluded by remember { mutableStateOf(emptyList<String>()) }
    var damageType by remember { mutableStateOf<Long?>(null) }
    val kind = rule?.kind ?: "attack"
    val spec = rule?.rule ?: item.data["damage"].objectValue()
    val choices = spec["type_choices"].arrayValue().mapNotNull { it.referenceId() }.distinct()
    val blocked = remember(derived) { spellCastingBlocked(derived.sheet, derived.items, derived.metadata) }
    val options = SpellRollOptions(kind = kind, optionKey = rule?.key ?: "damage", castLevel = circle,
        critical = critical, damageType = damageType, mode = mode, excludedBonuses = excluded)
    val validation = remember(derived, spell, options) {
        runCatching { spellRollRequest(derived.sheet, spell, options, derived.items, derived.metadata) }
    }
    val request = validation.getOrNull()
    val enabled = canRoll && !unprepared && !blocked && request != null
    val title = rule?.label ?: "Атака"
    FormDialog(onDismissRequest = close, scrollable = true,
        title = { ShareHeading("$title · " + item.name) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (kind == "attack" && request != null) {
                    AttackPreview(derived, request, listOf(FormulaSource("Бонус атаки", signed(spell.attack))),
                        mode, { mode = it }, { excluded = it })
                    val instances = spellInstances(spec, base, circle, spell.characterLevel)
                    if (instances > 1) ShareHint("Снарядов или лучей · $instances")
                } else if (request != null) {
                    if (rule != null) {
                        val terms = request.damageTerms.ifEmpty { listOf(SheetDamageTerm(request.formula.orEmpty())) }
                        SpellFormula(terms, spell, rule, circle, derived.sheet.highestSpellSlot(), derived.metadata,
                            damageType = damageType ?: choices.singleOrNull())
                    }
                    val save = request.eventData["savingThrow"].objectValue()
                    if (save.isNotEmpty()) ShareHint("Сложность спасброска · " + save.text("dc"))
                }
                val levels = (listOf(base) + slots.map { it["level"].number(base) }).distinct().sorted()
                if (spell.reference["slotless"] != JsonPrimitive(true) && base > 0 && levels.size > 1)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (level in levels) ShareChip(level == circle, { circle = level }) { Text("$level круг") }
                    }
                if (choices.size > 1) {
                    val labels = derived.metadata.suggests["12"].orEmpty().associate { it.id to it.value }
                    ChooseRow("Тип урона", choices.map { it.toString() to (labels[it] ?: "Тип №$it") },
                        listOfNotNull(damageType?.toString())) { damageType = it.toLong() }
                }
                if (kind == "damage") RollOptionRow {
                    RollOption("Критическое", critical, Res.drawable.lucide_zap) { critical = !critical }
                }
                if (unprepared) ShareHint("Подготовьте заклинание в книге, чтобы применить его.")
                if (blocked || !unprepared && request == null) {
                    validation.exceptionOrNull()?.message?.let { ShareHint(it) }
                }
                feedback()
            }
        }, confirmButton = {
            ShareButton({ request?.let(submit) }, enabled = enabled) { Text("Бросить") }
        }, dismissButton = { ShareTextButton(close) { Text("Отмена") } })
}
