package ru.dndshare.preview.characters

import ru.dndshare.preview.*

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.sylvieshare.ui.*

@Composable
internal fun EditableText(editor: SheetEditor, label: String, keys: List<String>) {
    val value = sheetValue(editor.sheet.values, sheetPath(*keys.toTypedArray()))
    val original = (value as? JsonPrimitive)?.contentOrNull.orEmpty()
    if (value is JsonObject || value is JsonArray) {
        ShareHint("Поле «$label» использует форматированный документ.")
        return
    }
    var text by remember(original) { mutableStateOf(original) }
    if (editor.canEdit) {
        ShareField(text, { text = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(label) })
        if (text != original) ShareButton({ editor.set(keys, JsonPrimitive(text)) },
            enabled = editor.enabled && text.isNotBlank()) { Text("Сохранить") }
    } else if (original.isNotBlank()) {
        ShareValueRow(label,plain(original),filled=true)
    }
}

@Composable
internal fun Inventory(editor: SheetEditor, derived: DndDerivedValues) {
    Wallet(editor,derived.metadata)
    StorageGrid(editor, derived)
}

/** The list owns vertical scrolling and its saved position. */
@Composable
internal fun SheetListPage(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = 1320.dp).fillMaxSize().imePadding().padding(horizontal = 16.dp)) {
            content()
        }
    }
}
