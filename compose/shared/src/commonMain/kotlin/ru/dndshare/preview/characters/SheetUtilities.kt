package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

private enum class UtilityEditor { Resources, Defenses, Training }

@Composable
internal fun SheetUtilities(editor: SheetEditor, derived: DndDerivedValues) {
    val sheet = editor.sheet
    val resources = LocalCombat.current.resources
    val actions = LocalCombat.current.manual
    val actionEditor = LocalManualActionEditor.current
    val defenses = remember(derived) { sheetDefenses(sheet, derived.items) }
    val training = remember(derived) { derived.proficiencyGroups() }
    var editing by remember { mutableStateOf<UtilityEditor?>(null) }
    var menu by remember { mutableStateOf(false) }
    if (!LocalSheetSidePanels.current && !editor.canEdit && sheet.values.dndConditionCount() > 0)
        StatusList(editor, derived)
    FeatureControls(editor, derived)
    ResourceRows(editor, derived, resources) { editing = UtilityEditor.Resources }
    if (actions.isNotEmpty()) ActionGroups(editor, derived, actions) { actionEditor?.open() }
    if (defenses.isNotEmpty()) UtilityCard("Защиты", editor, { editing = UtilityEditor.Defenses }) {
        val types = derived.metadata.suggests["12"].orEmpty().associate { it.id to it.value }
        for ((key, name) in defenseNames) {
            val names = defenses.filter { it.text("kind").ifBlank { "resistance" } == key }
                .mapNotNull { it["damage_type"].referenceId() }.distinct().map { types[it] ?: "Тип №" + it }
            if (names.isNotEmpty()) {
                Kicker(name)
                Text(names.joinToString(" · "))
            }
        }
    }
    if (training.isNotEmpty()) UtilityCard("Владения", editor, { editing = UtilityEditor.Training }) {
        for ((name, tags) in training) {
            Kicker(name)
            Text(tags.filter { it.isNotBlank() }.distinct().joinToString(" · "))
        }
    }
    if (!editor.canEdit) return
    Box {
        ShareTextButton({ menu = true }, enabled = editor.enabled) {
            Icon(painterResource(Res.drawable.lucide_settings), null, Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Настроить разделы")
        }
        if (menu) ShareActionMenu({ menu = false }, anchor = ShareMenuAnchor.Pointer) {
            fun open(target: UtilityEditor) {
                menu = false
                editing = target
            }
            SheetCommand("Ресурсы", Res.drawable.lucide_gem) { open(UtilityEditor.Resources) }
            if (actionEditor != null) SheetCommand("Добавить действие", Res.drawable.lucide_plus) {
                menu = false
                actionEditor.open()
            }
            SheetCommand("Защиты", Res.drawable.lucide_shield) { open(UtilityEditor.Defenses) }
            SheetCommand("Владения", Res.drawable.lucide_award) { open(UtilityEditor.Training) }
        }
    }
    val close = { editing = null }
    when (editing) {
        UtilityEditor.Resources -> ResourceSettings(editor, resources, close)
        UtilityEditor.Defenses -> Defenses(editor, derived, close)
        UtilityEditor.Training -> Training(editor, derived, close)
        null -> Unit
    }
}

@Composable
private fun UtilityCard(title: String, editor: SheetEditor, edit: () -> Unit, content: @Composable () -> Unit) {
    ShareTile(Modifier.fillMaxWidth(), padding = PaddingValues(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Kicker(title) }
            if (editor.canEdit) ShareIconButton(edit, Modifier.size(32.dp), enabled = editor.enabled) {
                Icon(painterResource(Res.drawable.lucide_pencil), "Изменить · " + title, Modifier.size(16.dp))
            }
        }
        content()
    }
}

@Composable
private fun Defenses(editor: SheetEditor, derived: DndDerivedValues, close: () -> Unit) {
    val defenses = remember(derived) { sheetDefenses(editor.sheet, derived.items) }
    val types = derived.metadata.suggests["12"].orEmpty().associate { it.id to it.value }
    val original=remember { runCatching { DefenseDraft.read(editor.sheet) }.getOrNull() }
    if (original==null) { FormatNotice(close);return }
    var draft by remember { mutableStateOf(if (original.rows.isEmpty()) original.add() else original) }
    val patches=remember(draft,editor.sheet) { runCatching { draft.changes(editor.sheet) } }
    ShareDialog(onDismissRequest=close,title={ ShareHeading("Защиты") },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            PreservedRowsHint(draft.preserved)
            for ((index,row) in draft.rows.withIndex()) {
                ShareTile(Modifier.fillMaxWidth(),color=Share.colors.raised) {
                    ChooseRow("Защита",defenseNames.toList(),listOf(row.text("kind").ifBlank { "resistance" })) {
                        draft=draft.update(index,kind=it)
                    }
                    val id=row["damage_type"].referenceId()
                    if (types.isNotEmpty()) ChooseRow("Урон",types.map { it.key.toString() to it.value },
                        listOfNotNull(id?.toString())) { draft=draft.update(index,damage=it.toLong()) }
                    else ShareHint("Загрузите словарь типов урона.")
                    ShareTextButton({ draft=draft.remove(index) }) { Text("Убрать",color=Share.colors.danger) }
                }
            }
            ShareSecondaryButton({ draft=draft.add() }) { Text("+ Защита") }
            val granted=defenses.drop(original.rows.size)
            if (granted.isNotEmpty()) Kicker("От способностей и состояний")
            for (row in granted) {
                val id=row["damage_type"].referenceId() ?: continue
                ShareValueRow(defenseNames[row.text("kind")] ?: "Защита",types[id] ?: "Тип №"+id)
            }
            patches.exceptionOrNull()?.let { ShareHint(it.message.orEmpty()) }
        }
    },confirmButton={ ShareButton({ patches.getOrNull()?.let { editor.apply(it, close) } },
        enabled=editor.enabled && !patches.getOrNull().isNullOrEmpty()) { Text("Сохранить") } },
        dismissButton={ ShareTextButton(close) { Text("Отмена") } })
}

@Composable
internal fun PreservedRowsHint(count:Int) {
    if (count>0) ShareHint("Строки в другом формате не показаны ($count). При сохранении они останутся без изменений.")
}

@Composable
private fun FormatNotice(close:()->Unit) {
    ShareDialog(onDismissRequest=close,title={ ShareHeading("Раздел недоступен для правки") },
        text={ Text("Формат этого раздела не поддерживается. Данные сохранены. Остальные разделы можно редактировать.") },
        confirmButton={ ShareTextButton(close) { Text("Закрыть") } })
}

@Composable
private fun Training(editor: SheetEditor, derived: DndDerivedValues, close: () -> Unit) {
    val groups = remember(derived) { derived.proficiencyGroups() }
    val initial=remember { runCatching { TrainingDraft.read(editor.sheet) }.getOrNull() }
    if (initial==null) { FormatNotice(close);return }
    var draft by remember { mutableStateOf(initial) }
    var name by remember { mutableStateOf("Доспехи") }
    var category by remember { mutableStateOf("") }
    var input by remember(name) { mutableStateOf("") }
    val tags=draft.tags(name)
    val state=remember(draft,editor.sheet) { runCatching { draft.changes(editor.sheet) } }
    ShareDialog(onDismissRequest=close,title={ ShareHeading("Владения") },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding(),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
            ChooseRow("Раздел",draft.names.map { it to it },listOf(name)) { name=it }
            val supported=name !in draft.values || draft.values[name] is JsonArray
            if (supported) {
                PreservedRowsHint(draft.preserved(name))
                for ((i,value) in tags.withIndex()) ShareValueRow(value,"Убрать",onClick={ draft=draft.remove(name,i) })
                val extras=groups[name].orEmpty().filterNot { it in initial.tags(name) }
                if (extras.isNotEmpty()) ShareHint("Получено от способностей · "+extras.joinToString())
                val options=derived.metadata.suggests[(proficiencyTypes[name] ?: 10L).toString()].orEmpty()
                    .map { it.value }.filter { label -> tags.none { it.equals(label,true) } }
                if (options.isNotEmpty()) ChooseRow("Из словаря",options.map { it to it },emptyList()) { draft=draft.add(name,it) }
                ShareLabeledField(input,{ input=it },"Своё значение")
                ShareSecondaryButton({ draft=draft.add(name,input);input="" },
                    enabled=input.isNotBlank() && tags.none { it.equals(input.trim(),true) }) { Text("Добавить") }
                if (name !in proficiencyTypes && tags.isEmpty() && draft.preserved(name)==0) ShareTextButton({
                    draft=draft.drop(name);name="Доспехи"
                }) { Text("Удалить пустой раздел") }
            } else ShareHint("Поле использует неизвестный формат.")
            HorizontalDivider()
            ShareLabeledField(category,{ category=it },"Новый раздел")
            ShareTextButton({ draft=draft.section(category);name=category.trim();category="" },
                enabled=category.isNotBlank() && draft.names.none { it.equals(category.trim(),true) }) { Text("Создать раздел") }
            state.exceptionOrNull()?.let { ShareHint(it.message.orEmpty()) }
        }
    },confirmButton={ ShareButton({ state.getOrNull()?.let { editor.apply(it, close) } },
        enabled=editor.enabled && !state.getOrNull().isNullOrEmpty()) { Text("Сохранить") } },
        dismissButton={ ShareTextButton(close) { Text("Отмена") } })
}
