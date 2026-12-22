package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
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
internal fun EditionSettings(editor: SheetEditor, change: (Edition) -> Unit) {
    val space = LocalSpace.current
    val sheet = editor.sheet
    val source = rememberRequest(space,cache = space::cachedSources) { space.sources() }
    var selected by remember { mutableStateOf<Edition?>(null) }
    Loaded(source) { sources ->
        val editions = sources.firstOrNull { it.id == sheet.sourceId }?.versions.orEmpty()
        if (editions.size <= 1) ShareHint("Других редакций этой системы нет.")
        for (edition in editions) {
            val current = edition.id == sheet.sourceVersionId
            ShareValueRow(edition.version, if (current) "Текущая" else "Выбрать",filled = current,
                onClick = if (!current) ({ selected = edition }) else null)
        }
    }
    selected?.let { target ->
        ShareDialog(onDismissRequest = { selected = null },
            title = { ShareHeading("Сменить редакцию на " + target.version + "?") },
            text = { Text("Классы, заклинания, способности и вещи останутся в прежней редакции. Проверьте их совместимость. Отмена предыдущих правок на устройстве станет недоступна.") },
            confirmButton = { ShareButton({ selected = null; change(target) }) { Text("Сменить") } },
            dismissButton = { ShareTextButton({ selected = null }) { Text("Отмена") } })
    }
}

@Composable
internal fun RowScope.MetricTitle(metric: HeaderMetric, close: () -> Unit, value: String, caption: String = "Итого") {
    Icon(painterResource(metric.icon), null, Modifier.size(22.dp), tint = Share.colors.highlight)
    Text(metric.title, Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 13.dp),
        style = MaterialTheme.typography.displayLarge, fontSize = 22.sp, lineHeight = 24.sp)
    ShareEditorTotal(caption, value, Share.colors.highlight)
    ShareIconButton(close) { Icon(painterResource(Res.drawable.lucide_x), "Закрыть", Modifier.size(18.dp)) }
}

@Composable
private fun MetricSwitch(label: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Share.colors.raised, MaterialTheme.shapes.small)
        .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 14.sp)
        ShareSwitch(checked, change, enabled = enabled)
    }
}

@Composable
internal fun MetricSettings(metric: HeaderMetric, editor: SheetEditor, derived: DndDerivedValues, close: () -> Unit) {
    val sheet = editor.sheet
    val field = metric.field
    val raw = sheet.values[field]
    val original = remember(editor.id, metric) { raw }
    val changed = original != raw
    val data = original.objectValue()
    val initiative = metric == HeaderMetric.Initiative
    val proficiency = metric == HeaderMetric.Proficiency
    val speed = metric == HeaderMetric.Speed
    val baseField = if (proficiency) "v" else "base"
    val initialBase = if (initiative && original is JsonPrimitive) original.number()
        else data[baseField].number(if (proficiency) 2 else 0)
    val flag = if (proficiency) "auto" else "use_dex"
    val initialFlag = if (proficiency) data[flag] != JsonPrimitive(false) else data[flag] == JsonPrimitive(true)
    var checked by remember { mutableStateOf(initialFlag) }
    val initial = remember(original) {
        ScoreDraft.read(buildJsonObject {
            put("base", initialBase)
            data["bonuses"]?.let { put("bonuses", it) }
        })
    }
    var score by remember { mutableStateOf(initial) }
    val draft = score
    val editable = editor.owner && draft != null && (original == null || original == JsonNull ||
        original is JsonObject || initiative && (original as? JsonPrimitive)?.intOrNull != null)
    val enabled = editor.enabled && !changed
    val limits = when (metric) {
        HeaderMetric.Speed -> 0..999
        HeaderMetric.Proficiency -> 0..99
        else -> -99..99
    }
    val usingBase = initiative || speed || proficiency && !checked
    val valid = draft != null && draft.total != null &&
        (!usingBase || draft.base.toIntOrNull() == initialBase || draft.base.toIntOrNull() in limits)
    val patches = remember(draft, checked, valid, changed) {
        if (!valid || changed || initial == null) emptyList()
        else {
            val next = data.toMutableMap()
            val bonuses = draft.save().getValue("bonuses")
            if (bonuses != initial.save()["bonuses"]) next["bonuses"] = bonuses
            if (usingBase && draft.base.toInt() != initialBase) next[baseField] = JsonPrimitive(draft.base.toInt())
            if ((proficiency || initiative) && initialFlag != checked) next[flag] = JsonPrimitive(checked)
            if (next == data) emptyList() else {
                if (initiative && original is JsonPrimitive && "base" !in next) next["base"] = JsonPrimitive(initialBase)
                listOf(SheetPatch(path = sheetPath("values",field), value = JsonObject(next)))
            }
        }
    }
    val engine = LocalSheetEngine.current
    val preview = rememberRequest(derived, patches, engine) {
        if (patches.isEmpty()) derived else {
            val next = sheet.copy(data = applySheetPatches(sheet.data, patches))
            DndDerivedValues(next, derived.items, derived.metadata).evaluate(engine, partial = true)
        }
    }
    val resolved = if (patches.isEmpty()) derived else preview.value
    val total = when {
        changed || editable && !valid || preview.failure != null -> "—"
        resolved == null -> "…"
        else -> metric.value(resolved) + if (speed) " фт" else ""
    }
    val canSave = enabled && patches.isNotEmpty() && resolved != null && preview.failure == null
    ShareEditorPanel(compact = LocalWindow.current == ShareWindow.Phone, close = close,
        title = { MetricTitle(metric, close, total) },
        actions = {
            if (editable) ShareEditorActions("Отмена", "Сохранить", canSave, close) { editor.apply(patches, close) }
            else ShareTextButton(close) { Text("Закрыть") }
        },
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (metric) {
                HeaderMetric.Armor -> {
                    val armor = derived.armor
                    ShareValueRow(armor.baseName, armor.baseValue.toString(), filled = true)
                    armor.shield?.let { ShareValueRow(it.name, signed(armor.shieldValue), filled = true) }
                    for ((name, value) in armor.features) ShareValueRow(name, signed(value))
                    if (armor.minimum > 0) ShareValueRow("Минимум", armor.minimum.toString())
                }
                HeaderMetric.Speed -> {
                    if (editable) StatBaseField(draft, enabled, limits, "Базовая скорость, фт") { score = it }
                    else ShareValueRow("Базовая скорость", "$initialBase фт")
                    val penalty = derived.armor.speedPenalty
                    if (penalty > 0) ShareValueRow("Штраф за доспех", "−$penalty фт")
                }
                HeaderMetric.Proficiency -> {
                    val level = sheet.values["lvl"].objectValue()["level"].number(1)
                    if (editable) MetricSwitch("По уровню персонажа", checked, enabled) { checked = it }
                    if (checked) ShareValueRow("Уровень $level", signed((level.coerceIn(1,20) + 3) / 4 + 1))
                    else if (editable) StatBaseField(draft, enabled, limits, "Базовый бонус") { score = it }
                    else ShareValueRow("Базовый бонус", signed(initialBase))
                }
                HeaderMetric.Initiative -> {
                    val dex = derived.metrics.stats.getValue("DEX").modifier
                    if (editable) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Базовый бонус", Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            ShareEditorInput(draft.base, { score = draft.base(it) }, "Базовый бонус",
                                Modifier.width(110.dp), enabled, signLabel = "Сменить знак")
                        }
                        MetricSwitch("Ловкость · " + signed(dex), checked, enabled) { checked = it }
                    } else {
                        ShareValueRow("Базовый бонус", signed(initialBase))
                        if (checked) ShareValueRow("Ловкость", signed(dex))
                    }
                }
                else -> error("Unsupported metric")
            }
            if (editable) StatBonusFields(draft, enabled) { score = it }
            else for (row in data["bonuses"].arrayValue().map { it.bonusRow() })
                ShareValueRow(row.label().ifBlank { "Бонус" }, signed(row["value"].number()))
            when {
                changed -> ShareHint("Показатель изменился. Откройте его заново.")
                editable && !valid -> ShareHint("Проверьте поправки и базовое значение.")
                preview.failure != null -> ShareHint(preview.failure.orEmpty())
            }
            if (initiative) {
                ShareMenuDivider()
                ShareSecondaryButton({
                    close()
                    editor.rolls.prompt(SheetRollRequest("Инициатива", kind = "initiative", ability = 2,
                        bonus = derived.initiativeScore()))
                }, Modifier.fillMaxWidth(), enabled = !editor.rolls.pending && patches.isEmpty() && !changed && valid) {
                    Icon(painterResource(Res.drawable.lucide_dices), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Бросить инициативу")
                }
                if (patches.isNotEmpty()) ShareHint("Сохраните изменения перед броском.")
            }
        }
    }
}
