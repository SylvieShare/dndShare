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
    var previousBooks by remember(context, original) { mutableStateOf(original.books.orEmpty()) }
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
        SourceSwitch("Все источники", draft.books == null) {
            if (it) previousBooks = draft.books.orEmpty()
            draft = draft.copy(books = if (it) null else previousBooks)
        }
        draft.books?.let { selected ->
            Loaded(request) { books ->
                if (books.isEmpty()) ShareHint("Для этой редакции пока нет книг.")
                BookFilterSection(books, selected) { draft = draft.copy(books = it) }
            }
            if (selected.isEmpty()) ShareHint("Доступны только личные записи и записи без книги.")
        }
        ShareMenuDivider()
        SourceSwitch("Показывать прежние версии", draft.allowLegacy) { draft = draft.copy(allowLegacy = it) }
        ShareHint("В списках появятся записи прежних версий и варианты, требующие адаптации.")
    }
}

@Composable
private fun SourceSwitch(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    ShareValueRow(label, "", onClick = { change(!checked) }) { ShareSwitch(checked, change) }
}
