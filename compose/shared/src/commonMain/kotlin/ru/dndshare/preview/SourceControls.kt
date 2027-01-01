package ru.dndshare.preview

import androidx.compose.runtime.*
import ru.dndshare.client.character.CatalogueScope
import ru.dndshare.client.model.Book
import ru.sylvieshare.ui.*

@Composable
internal fun SourceControls(original: CatalogueScope, draft: CatalogueScope, books: List<Book>,
    wizard: Boolean = false, change: (CatalogueScope) -> Unit) {
    var previousBooks by remember(original) { mutableStateOf(original.books.orEmpty()) }
    SourceSwitch("Все источники", draft.books == null) {
        if (it) previousBooks = draft.books.orEmpty()
        change(draft.copy(books = if (it) null else previousBooks))
    }
    draft.books?.let { selected ->
        if (books.isEmpty()) ShareHint("Для этой редакции пока нет книг.")
        BookFilterSection(books, selected) { change(draft.copy(books = it)) }
        if (selected.isEmpty()) ShareHint("Доступны только личные записи и записи без книги.")
    }
    ShareMenuDivider()
    SourceSwitch("Показывать прежние версии", draft.allowLegacy) { change(draft.copy(allowLegacy = it)) }
    ShareHint(if (wizard) "Для вариантов способностей и готового листа. Основные списки используют текущую редакцию."
        else "В списках появятся записи прежних версий и варианты, требующие адаптации.")
}

@Composable
private fun SourceSwitch(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    ShareValueRow(label, "", onClick = { change(!checked) }) { ShareSwitch(checked, change) }
}
