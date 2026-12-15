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

@Composable
internal fun SheetUtilities(editor:SheetEditor,derived:DndDerivedValues) {
    if (!editor.owner && editor.sheet.values["states"].arrayValue().isNotEmpty()) StatusList(editor,derived)
    Defenses(editor,derived)
    FeatureControls(editor,derived)
    ActionGroups(editor,derived)
    ShareTile(Modifier.fillMaxWidth(),color=Share.colors.surface,padding=PaddingValues(10.dp),gap=5.dp) {
        ResourceRows(editor,derived)
    }
    Training(editor,derived)
}

@Composable
private fun UtilityCard(title:String,add:String,editor:SheetEditor,empty:Boolean,edit:()->Unit,
                        content:@Composable ()->Unit) {
    if (empty && !editor.owner) return
    ShareTile(Modifier.fillMaxWidth(),color=Share.colors.surface,padding=PaddingValues(10.dp)) {
        if (empty) {
            ShareTextButton(edit,Modifier.fillMaxWidth(),enabled=editor.enabled) { Text("+ "+add) }
        } else {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Kicker(title) }
                if (editor.owner) ShareIconButton(edit,enabled=editor.enabled) {
                    Icon(painterResource(Res.drawable.lucide_pencil),"Изменить · "+title,Modifier.size(16.dp))
                }
            }
            content()
        }
    }
}

@Composable
private fun Defenses(editor:SheetEditor,derived:DndDerivedValues) {
    val defenses=remember(derived) { sheetDefenses(editor.sheet,derived.items) }
    val types=derived.metadata.suggests["12"].orEmpty().associate { it.id to it.value }
    var editing by remember { mutableStateOf(false) }
    UtilityCard("Защиты","Добавить защиту",editor,defenses.isEmpty(),{ editing=true }) {
        for ((key,name) in defenseNames) {
            val names=defenses.filter { it.text("kind").ifBlank { "resistance" }==key }
                .mapNotNull { it["damage_type"].referenceId() }.distinct().map { types[it] ?: "Тип №"+it }
            if (names.isNotEmpty()) {
                Kicker(name)
                Text(names.joinToString(" · "))
            }
        }
    }
    if (!editing) return
    val original=remember { runCatching { DefenseDraft.read(editor.sheet) }.getOrNull() }
    if (original==null) { FormatNotice { editing=false };return }
    var draft by remember { mutableStateOf(if (original.rows.isEmpty()) original.add() else original) }
    val patches=remember(draft,editor.sheet) { runCatching { draft.changes(editor.sheet) } }
    ShareDialog(onDismissRequest={ editing=false },title={ ShareHeading("Защиты") },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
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
    },confirmButton={ ShareButton({ patches.getOrNull()?.let { editor.apply(it) { editing=false } } },
        enabled=editor.enabled && !patches.getOrNull().isNullOrEmpty()) { Text("Сохранить") } },
        dismissButton={ ShareTextButton({ editing=false }) { Text("Отмена") } })
}

@Composable
private fun FormatNotice(close:()->Unit) {
    ShareDialog(onDismissRequest=close,title={ ShareHeading("Неизвестный формат данных") },
        text={ Text("Откройте запись на сайте. Значения не изменены.") },
        confirmButton={ ShareTextButton(close) { Text("Закрыть") } })
}

@Composable
private fun Training(editor:SheetEditor,derived:DndDerivedValues) {
    val groups=remember(derived) { derived.proficiencyGroups() }
    var editing by remember { mutableStateOf(false) }
    UtilityCard("Владения","Указать владения",editor,groups.isEmpty(),{ editing=true }) {
        for ((name,tags) in groups) {
            Kicker(name)
            Text(tags.filter { it.isNotBlank() }.distinct().joinToString(" · "))
        }
    }
    if (!editing) return
    val initial=remember { runCatching { TrainingDraft.read(editor.sheet) }.getOrNull() }
    if (initial==null) { FormatNotice { editing=false };return }
    var draft by remember { mutableStateOf(initial) }
    var name by remember { mutableStateOf("Доспехи") }
    var category by remember { mutableStateOf("") }
    var input by remember(name) { mutableStateOf("") }
    val tags=draft.tags(name)
    val state=remember(draft,editor.sheet) { runCatching { draft.changes(editor.sheet) } }
    ShareDialog(onDismissRequest={ editing=false },title={ ShareHeading("Владения") },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding(),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
            ChooseRow("Раздел",draft.names.map { it to it },listOf(name)) { name=it }
            val supported=name !in draft.values || draft.values[name] is JsonArray
            if (supported) {
                for ((i,value) in tags.withIndex()) ShareValueRow(value,"Убрать",onClick={ draft=draft.remove(name,i) })
                val extras=groups[name].orEmpty().filterNot { it in initial.tags(name) }
                if (extras.isNotEmpty()) ShareHint("Получено от способностей · "+extras.joinToString())
                val options=derived.metadata.suggests[(proficiencyTypes[name] ?: 10L).toString()].orEmpty()
                    .map { it.value }.filter { label -> tags.none { it.equals(label,true) } }
                if (options.isNotEmpty()) ChooseRow("Из словаря",options.map { it to it },emptyList()) { draft=draft.add(name,it) }
                ShareLabeledField(input,{ input=it },"Своё значение")
                ShareSecondaryButton({ draft=draft.add(name,input);input="" },
                    enabled=input.isNotBlank() && tags.none { it.equals(input.trim(),true) }) { Text("Добавить") }
                if (name !in proficiencyTypes && tags.isEmpty()) ShareTextButton({
                    draft=draft.drop(name);name="Доспехи"
                }) { Text("Удалить пустой раздел") }
            } else ShareHint("Поле использует неизвестный формат.")
            HorizontalDivider()
            ShareLabeledField(category,{ category=it },"Новый раздел")
            ShareTextButton({ draft=draft.section(category);name=category.trim();category="" },
                enabled=category.isNotBlank() && draft.names.none { it.equals(category.trim(),true) }) { Text("Создать раздел") }
            state.exceptionOrNull()?.let { ShareHint(it.message.orEmpty()) }
        }
    },confirmButton={ ShareButton({ state.getOrNull()?.let { editor.apply(it) { editing=false } } },
        enabled=editor.enabled && !state.getOrNull().isNullOrEmpty()) { Text("Сохранить") } },
        dismissButton={ ShareTextButton({ editing=false }) { Text("Отмена") } })
}
