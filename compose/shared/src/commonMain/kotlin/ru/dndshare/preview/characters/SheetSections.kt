package ru.dndshare.preview.characters

import ru.dndshare.preview.*

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.sylvieshare.ui.*

@Composable
internal fun EditableText(editor: SheetEditor, label: String, keys: List<String>, multiline: Boolean = false) {
    val value = sheetValue(editor.sheet.values, sheetPath(*keys.toTypedArray()))
    val original = (value as? JsonPrimitive)?.contentOrNull.orEmpty()
    if (value is JsonObject || value is JsonArray) {
        ShareHint("Поле «$label» использует форматированный документ.")
        return
    }
    var text by remember(original) { mutableStateOf(original) }
    if (editor.owner) {
        ShareField(text, { text = it }, Modifier.fillMaxWidth(), singleLine = !multiline,
            minLines = if (multiline) 6 else 1, label = { Text(label) })
        if (text != original) ShareButton({ editor.set(keys, JsonPrimitive(text)) },
            enabled = editor.enabled && (multiline || text.isNotBlank())) { Text("Сохранить") }
    } else Text(plain(original))
}

@Composable
internal fun RestControls(editor: SheetEditor, derived: DndDerivedValues) {
    val sheet = editor.sheet
    if (editor.owner) {
        var rest by remember { mutableStateOf("") }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("short" to "Короткий отдых", "long" to "Длинный отдых", "dawn" to "Рассвет").forEach { (id, label) ->
                ShareSecondaryButton({ rest = id }, enabled = editor.enabled) { Text(label) }
            }
        }
        if (rest.isNotBlank()) ShareDialog(
            onDismissRequest = { rest = "" }, text = { Text("Применить восстановление хитов и ресурсов по правилам персонажа?") },
            confirmButton = { ShareButton({
                val kind = rest
                rest = ""
                editor.edit { restPatches(sheet, buildJsonObject { put("kind", kind) }, derived.items) }
            }) { Text("Применить") } },
            dismissButton = { ShareTextButton({ rest = "" }) { Text("Отмена") } },
        )
    }
}

@Composable
internal fun OtherSheet(editor: SheetEditor, red: Boolean) {
    val values = editor.sheet.values
    EditableText(editor, if (red) "Псевдоним" else "Имя", if (red) listOf("identity", "handle") else listOf("char_name"))
    if (red) {
        val redData = rememberRequest(Unit) {
            WireJson.parseToJsonElement(ru.dndshare.resources.Res.readBytes("files/red.json").decodeToString()).jsonObject
        }
        val stats = redData.value?.get("stats").arrayValue().associate { it.jsonObject.text("key") to it.jsonObject.text("name") }
        val skills = redData.value?.get("skills").arrayValue().associate { it.jsonObject.text("key") to it.jsonObject.text("name") }
        val health = values["health"].objectValue()["current"].number()
        if (editor.enabled) Counter("Здоровье", health, 0..999) { editor.set(listOf("health", "current"), JsonPrimitive(it)) }
        else ShareValueRow("Здоровье", health.toString())
        values["stats"].objectValue().forEach { (name, value) -> ShareValueRow(stats[name] ?: name, value.number().toString()) }
        ShareHeading("Навыки")
        values["skills"].arrayValue().forEach { raw ->
            val row = raw.objectValue()
            ShareValueRow(skills[row.text("key")] ?: row.text("key"), row.text("rank"))
        }
    } else {
        for ((key, label) in listOf("clan" to "Клан", "mask" to "Маска", "persona" to "Амплуа",
            "nature" to "Натура", "sire" to "Сир")) {
            EditableText(editor, label, listOf(key))
        }
        for ((group, fields) in vtmPointGroups) {
            ShareHeading(group)
            for ((key, label) in fields) {
                val limit = if (key == "humanity" || key.startsWith("willpower_")) 10 else 5
                val points = values[key].number()
                if (editor.enabled && values[key] !is JsonObject && values[key] !is JsonArray) {
                    Counter(label, points, 0..limit) { editor.set(listOf(key), JsonPrimitive(it)) }
                } else ShareValueRow(label, points.toString())
            }
        }
        EditableText(editor, "Заметки", listOf("notes"), multiline = true)
    }
    Dice()
}

@Composable
internal fun ResourceRows(editor: SheetEditor, derived: DndDerivedValues) {
    val resources = resourceControls(editor.sheet, derived.items)
    if (resources.isEmpty()) ShareHint("Нет активных ресурсов")
    resources.forEach { resource ->
        if (editor.enabled) Counter(resource.title, resource.value, 0..resource.total.coerceAtLeast(0)) {
            editor.edit { listOf(resourceValuePatch(editor.sheet, resource, it)) }
        } else ShareValueRow(resource.title, "${resource.value} / ${resource.total}")
    }
}

@Composable
internal fun Abilities(editor: SheetEditor, derived: DndDerivedValues) {
    if (LocalWindow.current != ShareWindow.Desktop) ResourceRows(editor, derived)
    for ((key, title) in listOf("abilities_race" to "Происхождение", "abilities_class" to "Класс",
        "abilities_feats" to "Черты", "abilities_story" to "Сюжет")) {
        val entries = editor.sheet.values[key].arrayValue()
        if (entries.isNotEmpty()) ShareHeading(title)
        entries.forEach { raw ->
            val id = raw.referenceId() ?: raw.objectValue()["item_id"].referenceId()
            val item = derived.items[id]
            ShareTile(Modifier.fillMaxWidth()) {
                Text(item?.name ?: raw.objectValue().label().ifBlank { "Способность №$id" })
                item?.let { ShareHint(plain(it.data.text("desc"))) }
            }
        }
    }
}

@Composable
internal fun Spells(editor: SheetEditor, derived: DndDerivedValues) {
    val spells = editor.sheet.values["spells"].objectValue()
    if (spells.isEmpty()) ShareHint("У персонажа нет книги заклинаний.")
    for ((pool, entries) in spells["slot_pools"].objectValue()) {
        for (raw in entries.arrayValue()) {
            val row = raw.objectValue()
            val level = row["level"].number()
            val total = row["total"].number()
            val used = row["used"].number()
            val label = "Круг $level · из $total"
            if (editor.enabled) Counter(label, total - used, 0..total) {
                editor.edit { listOf(spellSlotUsedPatch(editor.sheet, pool, level, total - it)) }
            } else ShareValueRow(label, (total - used).toString())
        }
    }
    val nav = LocalNav.current
    for (raw in spells["tabs"].arrayValue()) {
        val tab = raw.objectValue()
        ShareHeading(tab.label())
        for (value in tab["spells"].arrayValue()) {
            val entry = value.objectValue()
            val id = entry.referenceId() ?: continue
            val spell = derived.items[id]
            Row(verticalAlignment = Alignment.CenterVertically) {
                ShareTextButton({ nav.go("/handbook/item/$id") }, Modifier.weight(1f)) { Text(spell?.name ?: "Заклинание №$id") }
                if (tab.text("mode") in setOf("prepared", "spellbook") && spell?.data?.get("lvl").number() > 0) {
                    ShareSwitch(entry["prepared"] == JsonPrimitive(true), { enabled ->
                        editor.edit { listOf(spellPreparationPatch(editor.sheet, entry.text("key"), enabled, derived.items)) }
                    }, enabled = editor.enabled)
                }
            }
        }
    }
}

@Composable
internal fun Inventory(editor: SheetEditor, derived: DndDerivedValues) {
    val model = editor.sheet.values["items"].objectValue()
    val sections = listOf("Экипировка" to model["equipped"].arrayValue()) +
        model["sections"].arrayValue().map { it.objectValue().label().ifBlank { "Сумка" } to it.objectValue()["items"].arrayValue() }
    if (sections.all { it.second.isEmpty() }) ShareHint("Инвентарь пуст.")
    for ((section, rows) in sections) {
        if (rows.isEmpty()) continue
        ShareHeading(section)
        rows.forEach { raw ->
            val entry = raw.objectValue()
            val uid = entry.text("uid")
            val id = entry["item_id"].referenceId()
            val item = derived.items[id]
            val name = entry["override"].objectValue().text("name").ifBlank { item?.name ?: "Предмет №$id" }
            val count = entry["count"].number(1)
            ShareTile(Modifier.fillMaxWidth()) {
                if (editor.enabled && uid.isNotBlank()) Counter(name, count, 1..1000000) { next ->
                    editor.edit { inventoryActionPatches(editor.sheet, uid, "inventory-count",
                        buildJsonObject { put("delta", next - count) }, derived.items) }
                } else ShareValueRow(name, count.toString())
                val equipped = model["equipped"].arrayValue().any { it.objectValue().text("uid") == uid }
                if (editor.owner && uid.isNotBlank() && (equipped || canEquipInventoryItem(item))) {
                    ShareTextButton({ editor.edit {
                        inventoryActionPatches(editor.sheet, uid, "inventory-equip", buildJsonObject {}, derived.items)
                    } }, enabled = editor.enabled) { Text(if (equipped) "Снять" else "Экипировать") }
                }
            }
        }
    }
    val amounts = editor.sheet.values["money"].objectValue()["amounts"].objectValue()
    if (amounts.isNotEmpty()) ShareHeading("Деньги")
    listOf("Медные", "Серебряные", "Золотые", "Электрум", "Платиновые").forEachIndexed { index, name ->
        val key = (index + 1).toString()
        if (key in amounts) {
            val amount = amounts[key].number()
            if (editor.enabled) Counter(name, amount, 0..Int.MAX_VALUE) { editor.set(listOf("money", "amounts", key), JsonPrimitive(it)) }
            else ShareValueRow(name, amount.toString())
        }
    }
}

@Composable
internal fun Actions(derived: DndDerivedValues) {
    var result by remember { mutableStateOf("") }
    if (result.isNotEmpty()) ShareHeading(result)
    for (row in derived.sheet.values["weapon"].arrayValue()) {
        val entry = row.objectValue()
        val view = weaponReadout(derived.sheet, entry, derived.items, derived.metadata) ?: continue
        ShareTile(Modifier.fillMaxWidth()) {
            ShareHeading(view.item.name)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShareSecondaryButton({
                    val request = weaponAttackRequest(derived.sheet, entry.text("uid"), WeaponRollOptions(), derived.items, derived.metadata)
                    result = "Атака · " + rollSheet(request, derived).total
                }) { Text("Атака " + signed(view.attack)) }
                ShareSecondaryButton({
                    result = runCatching { "Урон · " + rollDice(view.expression()).total }.getOrDefault("Проверьте формулу")
                }) { Text(view.expression()) }
            }
        }
    }
    ShareHeading("Бросок кубиков")
    Dice()
}

@Composable
internal fun Personality(editor: SheetEditor) {
    if (editor.owner) PortraitField(editor.sheet.values["ava"] as? JsonObject, false, editor.enabled) { image ->
        editor.set(listOf("ava"), image ?: JsonNull)
    }
    for ((field, title) in listOf("name" to "Имя", "person_age" to "Возраст", "person_eyes" to "Глаза",
        "person_hair" to "Волосы", "person_skin" to "Кожа", "person_bonds" to "Привязанности",
        "person_flaws" to "Слабости", "notes" to "Заметки")) {
        EditableText(editor, title, listOf(field), multiline = field in listOf("person_bonds","person_flaws","notes"))
    }
}

@Composable
internal fun QuickRules(edition: String) {
    val nav = LocalNav.current
    ShareHeading("Памятка")
    if (edition == "2024") ShareButton({ nav.go("/rules/dnd5e/2024") }) { Text("Правила 2024") }
    else for ((slug, label) in listOf("combat-turn" to "Ход в бою", "checks" to "Проверки", "health" to "Здоровье",
        "spellcasting" to "Заклинания", "conditions" to "Состояния")) {
        ShareValueRow(label, "›", filled = true, onClick = { nav.go("/rules/dnd5e/2014/" + slug) })
    }
}
