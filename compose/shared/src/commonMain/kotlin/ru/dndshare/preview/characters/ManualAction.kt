package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ru.dndshare.client.character.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal val LocalManualActionEditor = staticCompositionLocalOf<ManualActionEditor?> { null }

internal class ManualActionEditor {
    private class Draft(val original: FeatureAction?)
    private var draft by mutableStateOf<Draft?>(null)

    fun open(action: FeatureAction? = null) {
        draft = Draft(action)
    }

    @Composable
    fun Form(editor: SheetEditor, combat: CombatActions) {
        val opened = draft ?: return
        val current = opened.original?.let { original ->
            combat.manual.firstOrNull { it.manualIndex == original.manualIndex }
        }
        key(opened) {
            ManualAction(editor, opened.original, current) { draft = null }
        }
    }
}

@Composable
private fun ManualAction(editor: SheetEditor, original: FeatureAction?, previous: FeatureAction?, close: () -> Unit) {
    var draft by remember { mutableStateOf(ManualActionDraft.read(original)) }
    var removing by remember { mutableStateOf(false) }
    val stable = previous?.definition == original?.definition && previous?.manualIndex == original?.manualIndex
    val enabled = editor.enabled && stable
    val issue = draft.issue(original)
    val changes = if (issue == null) draft.changes(original) else null
    fun commit(remove: Boolean) {
        editor.checked(close) {
            listOf(editor.sheet.manualActionPatch(original, if (remove) null else requireNotNull(changes)))
        }
    }

    FormDialog(onDismissRequest = close, scrollable = true,
        title = { ShareHeading(if (removing) "Удалить действие?" else "Своё действие") },
        text = {
            if (removing) Text(original?.title.orEmpty())
            else Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!stable) ShareHint("Действие изменилось. Откройте его заново.")
                ShareLabeledField(draft.title, { draft = draft.copy(title = it.take(160)) }, "Название", enabled = enabled)
                if (enabled) ChooseRow("Тип", featureActionTypes.keys.map { it to featureActionLabel(it) }, listOf(draft.type)) {
                    draft = draft.selecting(it)
                } else ShareValueRow("Тип", featureActionLabel(draft.type), filled = true)
                if (draft.type == "timed") ManualActionTime(draft.time,enabled) { draft = draft.copy(time = it) }
                DescriptionField(draft.description,"Описание",enabled=enabled) { draft = draft.copy(description = it) }
                ShareField(draft.requirements, { draft = draft.copy(requirements = it) },
                    Modifier.fillMaxWidth().semantics { contentDescription = "Условия" },
                    enabled = enabled, minLines = 2, maxLines = 5, label = { Text("Условия") },
                    placeholder = { Text("По одному условию на строку") })
                if (issue != null && draft.title.isNotBlank()) ShareHint(issue)
                if (original != null) ShareTextButton({ removing = true }, enabled = enabled) { Text("Удалить") }
            }
        },
        confirmButton = {
            ShareButton({ commit(removing) }, enabled = enabled && (removing || changes?.isNotEmpty() == true),
                destructive = removing) { Text(if (removing) "Удалить" else "Сохранить") }
        },
        dismissButton = { ShareTextButton(close) { Text("Отмена") } },
    )
}

@Composable
private fun ManualActionTime(value: ActionTimeDraft, enabled: Boolean, change: (ActionTimeDraft) -> Unit) {
    if (enabled) ChooseRow("Время выполнения", listOf("" to "Не задано") + timedActionLabels.toList(), listOf(value.kind)) { kind ->
        if (kind != value.kind) change(value.copy(kind = kind, amount = value.amount.ifBlank { "1" }))
    } else ShareValueRow("Время выполнения", timedActionLabels[value.kind] ?: "Не задано", filled = true)
    when (value.kind) {
        "custom" -> ShareLabeledField(value.custom,{ change(value.copy(custom=it)) },"Своё время", enabled=enabled)
        in timedActionLabels -> ShareLabeledField(value.amount,{ change(value.copy(amount=it)) },
            "Количество времени", enabled=enabled, keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
    }
}
