package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import ru.dndshare.client.character.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

/** Each field supplies its patches and value selector. Preview and commit use the same draft. */
@Composable
internal fun NumericEditor(
    editor: SheetEditor,
    derived: DndDerivedValues,
    patches: List<SheetPatch>,
    changed: Boolean,
    valid: Boolean,
    close: () -> Unit,
    editable: Boolean = true,
    value: (DndDerivedValues) -> String,
    title: @Composable RowScope.(String) -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val engine = LocalSheetEngine.current
    val sheet = editor.sheet
    val preview = rememberRequest(derived, patches, engine) {
        if (patches.isEmpty()) derived else {
            val next = sheet.copy(data = applySheetPatches(sheet.data, patches))
            DndDerivedValues(next, derived.items, derived.metadata).evaluate(engine, partial = true)
        }
    }
    val resolved = if (patches.isEmpty()) derived else preview.value
    val total = when {
        changed || !valid || preview.failure != null -> "—"
        resolved == null -> "…"
        else -> value(resolved)
    }
    val canSave = editor.enabled && valid && !changed && patches.isNotEmpty() &&
        resolved != null && preview.failure == null
    ShareEditorPanel(compact = LocalWindow.current == ShareWindow.Phone, close = close,
        title = { title(total) },
        actions = {
            if (editable) ShareEditorActions("Отмена", "Сохранить", canSave, close) { editor.apply(patches, close) }
            else ShareTextButton(close) { Text("Закрыть") }
        },
    ) {
        if (changed) ShareHint("Показатель изменился. Откройте его заново.")
        else {
            content()
            preview.failure?.let { ShareHint(it) }
        }
    }
}
