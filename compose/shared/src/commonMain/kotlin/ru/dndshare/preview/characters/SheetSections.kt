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
        if (multiline && editor.sheet.templateName=="DND5") DescriptionField(text,label,minLines=6) { text=it }
        else ShareField(text, { text = it }, Modifier.fillMaxWidth(), singleLine = !multiline,
            minLines = if (multiline) 6 else 1, label = { Text(label) })
        if (text != original) ShareButton({ editor.set(keys, JsonPrimitive(text)) },
            enabled = editor.enabled && (multiline || text.isNotBlank())) { Text("Сохранить") }
    } else if (multiline) RichDescription(original) else Text(plain(original))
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
internal fun ResourceRows(editor: SheetEditor, derived: DndDerivedValues) {
    val resources = resourceControls(editor.sheet, derived.items)
    if (resources.isEmpty()) ShareHint("Нет активных ресурсов")
    for ((row,_) in inventoryInstances(editor.sheet)) {
        val uid=row.text("uid")
        if (row["params"].objectValue()["magic"].objectValue()["last_charge_check"].objectValue().text("status")=="pending")
            LastCharge(editor,uid)
    }
    resources.forEach { resource ->
        if (editor.enabled) Counter(resource.title, resource.value, 0..resource.total.coerceAtLeast(0)) {
            editor.edit { resourceChangePatches(editor.sheet, resource, it, derived.items) }
        } else ShareValueRow(resource.title, "${resource.value} / ${resource.total}")
    }
}

@Composable
internal fun Abilities(editor: SheetEditor, derived: DndDerivedValues) {
    if (LocalWindow.current != ShareWindow.Desktop) ResourceRows(editor, derived)
    val groups = derived.proficiencyGroups()
    if (groups.isNotEmpty()) {
        ShareHeading("Владения")
        for ((label,values) in groups) {
            ShareValueRow(label,values.filter { it.isNotBlank() }.distinct().joinToString(" · "),filled=true)
        }
    }
    for (section in FeatureSection.entries) {
        val key=section.field
        val title=section.title
        val entries = editor.sheet.values[key].arrayValue()
        if (entries.isNotEmpty()) ShareHeading(title)
        entries.forEach { raw ->
            val id = raw.referenceId() ?: raw.objectValue()["item_id"].referenceId()
            val item = derived.items[id]
            ShareTile(Modifier.fillMaxWidth()) {
                Text(item?.name ?: raw.objectValue().label().ifBlank { "Способность №$id" })
                item?.let {
                    val description = it.data.text("desc").ifBlank { it.data.text("description") }
                    if (description.isNotBlank()) RichDescription(description)
                    if (it.data["ability_selection"] is JsonObject) AbilityPicker(editor,derived,it)
                    for (summary in featureChoiceLabels(it,raw.objectValue(),derived)) ShareHint(summary)
                    if (section==FeatureSection.Feat && raw.objectValue()["requirements_met"]==JsonPrimitive(false)) {
                        Text("Требования не выполнены",color=Share.colors.danger)
                        val reasons=sheetFeatRequirements(editor.sheet,it,derived.items,derived.metadata)
                        if (reasons.isNotEmpty()) ShareHint(reasons.joinToString(" · "))
                    }
                }
            }
        }
    }
    FeatureManager(editor,derived)
}

@Composable
internal fun Inventory(editor: SheetEditor, derived: DndDerivedValues) {
    StorageGrid(editor, derived)
    Wallet(editor,derived.metadata)
}

@Composable
internal fun Actions(editor: SheetEditor, derived: DndDerivedValues) {
    AttackList(editor,derived)
    if (LocalWindow.current != ShareWindow.Desktop) {
        StatusList(editor, derived)
        FeatureControls(editor, derived)
        ActionGroups(editor, derived)
        ShareHeading("Бросок кубиков")
        Dice()
    }
}

@Composable
internal fun Personality(editor: SheetEditor) {
    if (editor.owner) PortraitField(editor.sheet.values["ava"] as? JsonObject, false, editor.enabled) { image ->
        editor.set(listOf("ava"), image ?: JsonNull)
    }
    for ((field, title) in listOf("name" to "Имя", "person_age" to "Возраст", "person_eyes" to "Глаза",
        "person_hair" to "Волосы", "person_skin" to "Кожа", "person_bonds" to "Привязанности",
        "person_height" to "Рост", "person_weight" to "Вес", "person_alignment" to "Мировоззрение",
        "person_traits" to "Черты характера", "person_ideals" to "Идеалы", "person_flaws" to "Слабости",
        "person_backstory" to "Предыстория", "person_allies" to "Союзники и организации",
        "person_appearance" to "Внешность", "notes" to "Заметки")) {
        EditableText(editor, title, listOf(field), multiline = field in listOf("person_bonds","person_flaws","notes",
            "person_traits","person_ideals","person_backstory","person_allies","person_appearance"))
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
