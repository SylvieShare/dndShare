package ru.dndshare.preview.catalogue

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal data class ListSelection(val books:Set<Long>,val fields:JsonObject,val group:String) {
    val size get()=books.size+fields.size+if(group.isBlank()) 0 else 1

    fun toggle(path: String, value: JsonPrimitive, logical: Boolean): ListSelection {
        val next = fields.toMutableMap()
        if (logical) {
            if (next[path] == value) next.remove(path) else next[path] = value
        } else {
            val current = (fields[path] as? JsonArray).orEmpty()
            val remaining = current.filterNot { it.jsonPrimitive.content == value.content }
            val chosen = if (remaining.size == current.size) current + value else remaining
            if (chosen.isEmpty()) next.remove(path) else next[path] = JsonArray(chosen)
        }
        return copy(fields = JsonObject(next))
    }

    fun route(type:Long?,version:Long,search:String):String {
        val path=type?.let { "/handbook/objects/$it" } ?: "/search"
        val args=buildList {
            add("sourceVersionId=$version")
            if(search.isNotBlank()) add("q="+encodeQueryValue(search.trim()))
            if(books.isNotEmpty()) add("contentSourceIds="+books.sorted().joinToString(","))
            if(group.isNotEmpty()) add("group="+group)
            if(fields.isNotEmpty()) add("filters="+encodeQueryValue(fields.toString()))
        }
        return path+"?"+args.joinToString("&")
    }

    companion object {
        fun read(route:String):ListSelection {
            val books=listOfNotNull(linkArgument(route,"contentSourceIds"),linkArgument(route,"book"))
                .flatMap { it.split(',') }.mapNotNull { it.toLongOrNull() }.toSet()
            return ListSelection(books,catalogueFilters(linkArgument(route,"filters")),linkArgument(route,"group").orEmpty())
        }
    }
}

@Composable
internal fun FilterDialog(context:GameContext,index:Index?,type:Long?,facets:List<CatalogueFacet>,
                          local:Library?,original:ListSelection,term:String,action:Action,
                          apply:(ListSelection)->Unit,close:()->Unit) {
    val repo=LocalSpace.current.catalogue
    val options=rememberRequest(context,facets,local) { catalogueOptions(repo,context,facets,local) }
    var selected by remember { mutableStateOf(original) }
    val link=selected.route(type,context.sourceVersionId,term)
    val grouped=facets.filter { it.grouped && !options.value?.get(it.path).isNullOrEmpty() }
    val heading: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            ShareHeading("Фильтры", Modifier.weight(1f))
            if (selected.size > 0) ShareTextButton({ selected = ListSelection.read("") }) { Text("Сбросить") }
        }
    }
    val confirm: @Composable () -> Unit = {
        ShareButton({ apply(selected) }, enabled = link.length <= 1024, busy = action.busy) { Text("Применить") }
    }
    val content: @Composable () -> Unit = {
        Feedback(action)
        if (grouped.isNotEmpty()) ChooseRow("Группировать",
            listOf("" to "Без группировки") + grouped.map { it.path to it.name },
            listOf(selected.group)) { selected = selected.copy(group = it) }
        val books = index?.books.orEmpty()
        if (books.isNotEmpty()) {
            FilterSection("Книги", books.map { JsonPrimitive(it.id) to it.name },
                selected.books.map { it.toString() }.toSet()) { value ->
                val id = value.long
                selected = selected.copy(books = if (id in selected.books) selected.books - id else selected.books + id)
            }
        }
        Loaded(options) { values ->
            for (field in facets) key(field.path) {
                val current = selected.fields[field.path]
                val checked = when (current) {
                    is JsonArray -> current.map { it.jsonPrimitive.content }.toSet()
                    is JsonPrimitive -> setOf(current.content)
                    else -> emptySet()
                }
                FilterSection(field.name, values[field.path].orEmpty(), checked) {
                    selected = selected.toggle(field.path, it, field.logical)
                }
            }
        }
        if (selected.size == 0 && books.isEmpty() && options.value?.values?.all { it.isEmpty() } == true)
            ShareHint("В этой коллекции пока нет фильтров.")
        if (link.length > 1024) ShareHint("Для ссылки выбрано слишком много значений.")
    }
    if (LocalWindow.current == ShareWindow.Phone) {
        FormDialog(close, title = heading, scrollable = true,
            text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { content() } },
            confirmButton = confirm, dismissButton = { ShareTextButton(close) { Text("Отмена") } })
    } else {
        ShareActionMenu(close, anchor = ShareMenuAnchor.End, width = 392.dp, maxHeight = 620.dp,
            header = { Box(Modifier.padding(8.dp)) { heading() } },
            footer = {
                Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.End) {
                    ShareTextButton(shareMenuExitAction(close)) { Text("Отмена") }
                    confirm()
                }
            }) {
            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
        }
    }
}

@Composable
private fun FilterSection(title: String, options: List<Pair<JsonPrimitive, String>>,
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

internal fun groupedRows(rows:List<CatalogueItem>,field:String,labels:List<Pair<JsonPrimitive,String>>):
    List<Pair<String,List<CatalogueItem>>> {
    if(field.isBlank()) return listOf("" to rows)
    val groups=linkedMapOf<String,MutableList<CatalogueItem>>()
    for (row in rows) {
        for(value in row.facetValues(field).ifEmpty { listOf("") }) groups.getOrPut(value) { mutableListOf() }.add(row)
    }
    val order=labels.map { it.first.content }
    val sorted=groups.keys.sortedWith(compareBy<String> { if(it.isBlank()) 2 else if(it in order) 0 else 1 }
        .thenBy { order.indexOf(it) }.thenBy { it })
    return sorted.map { k->
        val title=labels.firstOrNull { it.first.content==k }?.second ?: k.ifBlank { "Без значения" }
        title to groups.getValue(k)
    }
}

@Composable
internal fun ActiveFilters(context: GameContext, selection: ListSelection, facets: List<CatalogueFacet>,
                           index: Index?, local: Library?, apply: (ListSelection) -> Unit) {
    val repo = LocalSpace.current.catalogue
    val active = facets.filter { it.path in selection.fields }
    val options = rememberRequest(context, active, local) { catalogueOptions(repo, context, active, local) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (selection.size > 1) ShareTextButton({ apply(ListSelection.read("")) }) { Text("Сбросить все") }
        for (id in selection.books) {
            val book = index?.books?.find { it.id == id }
            val label = book?.code?.ifBlank { book.name } ?: "Книга №$id"
            ShareChip(true, { apply(selection.copy(books = selection.books - id)) }) { Text("$label  ×") }
        }
        for ((path, value) in selection.fields) {
            val name = facets.find { it.path == path }?.name ?: path
            val suffix = when {
                value is JsonArray -> {
                    val option = value.singleOrNull()?.jsonPrimitive?.content
                    val label = options.value?.get(path)?.firstOrNull { it.first.content == option }?.second
                    " · " + (label ?: option ?: value.size.toString())
                }
                value == JsonPrimitive(true) -> " · Да"
                else -> " · Нет"
            }
            ShareChip(true, { apply(selection.copy(fields = JsonObject(selection.fields - path))) }) {
                Text(name + suffix + "  ×")
            }
        }
        if (selection.group.isNotBlank()) {
            val name = facets.find { it.path == selection.group }?.name ?: selection.group
            ShareChip(true, { apply(selection.copy(group = "")) }) { Text("Группа · $name  ×") }
        }
    }
}
