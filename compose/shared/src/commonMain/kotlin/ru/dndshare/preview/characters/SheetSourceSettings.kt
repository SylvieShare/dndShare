package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import ru.dndshare.client.character.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun SheetSourceSettings(editor: SheetEditor, close: () -> Unit) {
    val sheet = editor.sheet
    val context = sheet.catalogueContext()
    val repo = LocalSpace.current.catalogue
    val request = rememberRequest(context, repo) {
        repo.offline(context.sourceId)?.metadata?.books ?: repo.handbookIndex(context).books
    }
    val original = sheet.catalogueSources().catalogueScope()
    var draft by remember(context, original) { mutableStateOf(original) }
    ShareEditorPanel(compact = LocalWindow.current == ShareWindow.Phone, close = close,
        title = {
            Icon(painterResource(Res.drawable.lucide_book_open), null, Modifier.size(21.dp), tint = Share.colors.highlight)
            ShareHeading("Источники персонажа", Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 13.dp))
            ShareIconButton(close) { Icon(painterResource(Res.drawable.lucide_x), "Закрыть", Modifier.size(18.dp)) }
        },
        actions = {
            ShareEditorActions("Отмена", "Сохранить", editor.enabled && draft != original, close) {
                editor.checked(close) { catalogueScopePatch(sheet.data, draft) }
            }
        }) {
        ShareHint("Изменения влияют на доступные варианты. Уже добавленные записи останутся на листе.")
        Loaded(request) { books -> SourceControls(original, draft, books) { draft = it } }
    }
}
