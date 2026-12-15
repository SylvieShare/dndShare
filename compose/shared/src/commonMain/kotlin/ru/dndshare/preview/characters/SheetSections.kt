package ru.dndshare.preview.characters

import ru.dndshare.preview.*

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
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
internal fun Abilities(editor: SheetEditor, derived: DndDerivedValues) {
    if (LocalWindow.current!=ShareWindow.Desktop) SheetUtilities(editor,derived)
    var selected by remember { mutableStateOf<FeatureSection?>(null) }
    val sections=listOf(FeatureSection.Class,FeatureSection.Race,FeatureSection.Story,FeatureSection.Feat)
    val visible=sections.filter { it!=FeatureSection.Story || editor.owner || editor.sheet.values[it.field].arrayValue().isNotEmpty() }
    for (section in visible) key(section) {
        val entries=editor.sheet.values[section.field].arrayValue()
        ShareTile(Modifier.fillMaxWidth(),color=Share.colors.surface,padding=PaddingValues(14.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Kicker(section.title) }
                if (editor.owner && editor.sheet.sourceVersionId!=null) ShareIconButton({ selected=section },enabled=editor.enabled) {
                    Icon(painterResource(Res.drawable.lucide_plus),"Изменить · "+section.title,Modifier.size(17.dp),
                        tint=Share.colors.highlight)
                }
            }
            if (entries.isEmpty()) ShareHint("—")
            for ((i,raw) in entries.withIndex()) {
                if (i>0) HorizontalDivider(color=Share.colors.border)
                val id=raw.referenceId() ?: raw.objectValue()["item_id"].referenceId()
                val item=derived.items[id]
                Text(item?.name ?: raw.objectValue().label().ifBlank { "Способность №$id" },style=MaterialTheme.typography.titleSmall)
                if (item!=null) {
                    val description=item.data.text("desc").ifBlank { item.data.text("description") }
                    if (description.isNotBlank()) RichDescription(description)
                    if (item.data["ability_selection"] is JsonObject) AbilityPicker(editor,derived,item)
                    for (summary in featureChoiceLabels(item,raw.objectValue(),derived)) ShareHint(summary)
                    if (section==FeatureSection.Feat && raw.objectValue()["requirements_met"]==JsonPrimitive(false)) {
                        Text("Требования не выполнены",color=Share.colors.danger)
                        val reasons=sheetFeatRequirements(editor.sheet,item,derived.items,derived.metadata)
                        if (reasons.isNotEmpty()) ShareHint(reasons.joinToString(" · "))
                    }
                }
            }
        }
    }
    FeatureManager(editor,derived,selected) { selected=null }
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
