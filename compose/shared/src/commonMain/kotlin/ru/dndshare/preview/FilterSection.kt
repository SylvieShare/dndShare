package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.model.Book
import ru.dndshare.data.searchKey
import ru.sylvieshare.ui.*

@Composable
internal fun BookFilterSection(books: List<Book>, checked: Set<Long>, change: (Set<Long>) -> Unit) {
    if (books.isEmpty()) return
    FilterSection("Книги", books.map { JsonPrimitive(it.id) to it.name },
        checked.map { it.toString() }.toSet()) { value ->
        val id = value.long
        change(if (id in checked) checked - id else checked + id)
    }
}

@Composable
internal fun FilterSection(title: String, options: List<Pair<JsonPrimitive, String>>,
                          checked: Set<String>, toggle: (JsonPrimitive) -> Unit) {
    if (options.isEmpty()) return
    var query by remember { mutableStateOf("") }
    val search = query.searchKey()
    val visible = options.filter { (value, label) -> value.content in checked || label.searchKey().contains(search) }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        ShareHint(if (checked.isEmpty()) title else "$title · " + checked.size)
        if (options.size > 12) SearchField(query, "Поиск по вариантам") { query = it }
        if (visible.isEmpty()) ShareHint("Нет совпадений")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((value, label) in visible) ShareChip(value.content in checked, { toggle(value) }) { Text(label) }
        }
    }
}
