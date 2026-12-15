package ru.dndshare.preview.characters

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
internal fun MetricSettings(title: String, editor: SheetEditor, derived: DndDerivedValues) {
    val sheet = editor.sheet
    val key = when (title) { "КД" -> "armor"; "Скорость" -> "speed"; else -> "prof_bonus" }
    val raw = sheet.values[key]
    val current = raw.objectValue()
    val bonuses = current["bonuses"].arrayValue()
    val editable = editor.enabled && (raw == null || raw is JsonObject || raw == JsonNull)
    fun field(name: String, value: JsonElement) {
        editor.edit { listOf(SheetPatch(path = sheetPath("values",key),value = JsonObject(current + (name to value)))) }
    }
    when (title) {
        "КД" -> {
            val armor = derived.armor
            ShareHeading("Класс доспеха · " + armor.total)
            ShareValueRow(armor.baseName,armor.baseValue.toString())
            armor.shield?.let { ShareValueRow(it.name,signed(armor.shieldValue)) }
            for ((label,bonus) in armor.features) ShareValueRow(label,signed(bonus))
            if (armor.minimum > 0) ShareValueRow("Минимум",armor.minimum.toString())
        }
        "Скорость" -> {
            ShareHeading("Скорость · ${derived.speed()} фт.")
            val base = current["base"].number()
            if (editable) Counter("Базовая",base,0..999) { field("base",JsonPrimitive(it)) }
            else ShareValueRow("Базовая",base.toString())
            if (derived.armor.speedPenalty > 0) ShareValueRow("Штраф за доспех",signed(-derived.armor.speedPenalty))
        }
        else -> {
            val auto = current["auto"] != JsonPrimitive(false)
            ShareHeading("Бонус мастерства · " + signed(derived.proficiency))
            if (editable) {
                ShareValueRow("По уровню",if (auto) "Да" else "Нет",onClick = { field("auto",JsonPrimitive(!auto)) })
                if (!auto) Counter("Базовый бонус",current["v"].number(2),0..99) { field("v",JsonPrimitive(it)) }
            }
        }
    }
    if (bonuses.isNotEmpty()) ShareHint("Поправки")
    for ((i,bonus) in bonuses.withIndex()) {
        val row = bonus.bonusRow()
        val mutable = editable && row["readonly"] != JsonPrimitive(true)
        val label = row.label().ifBlank { "Поправка №" + (i+1) }
        if (mutable) {
            Counter(label,row["value"].number(),-99..99) { n ->
                val updated = JsonObject(row + ("value" to JsonPrimitive(n)))
                field("bonuses",JsonArray(bonuses.toMutableList().apply { set(i,updated) }))
            }
            ShareTextButton({ field("bonuses",JsonArray(bonuses.filterIndexed { index,_ -> i != index })) }) {
                Text("Убрать поправку")
            }
        } else ShareValueRow(label,signed(row["value"].number()))
    }
    if (editable) {
        var name by remember { mutableStateOf("") }
        var amount by remember { mutableIntStateOf(1) }
        ShareLabeledField(name,{ name = it.take(100) },"Название поправки")
        Counter("Значение",amount,-99..99) { amount = it }
        ShareSecondaryButton({
            val row = buildJsonObject { put("name",name.trim()); put("value",amount) }
            field("bonuses",JsonArray(bonuses + row))
            name = ""; amount = 1
        },enabled = name.isNotBlank()) { Text("Добавить поправку") }
    }
}
