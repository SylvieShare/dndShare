package ru.dndshare.preview.catalogue

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal data class ListSelection(val books:Set<Long>,val fields:JsonObject,val group:String) {
    val filterCount get()=fields.size+if(group.isBlank()) 0 else 1
    val size get()=books.size+filterCount

    fun withDefaultBooks(saved: Set<Long>): ListSelection =
        if (books.isEmpty() && saved.isNotEmpty()) copy(books = saved) else this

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

    fun route(type:Long?,version:Long,search:String,item:Long?=null):String {
        val path=type?.let { "/handbook/objects/$it" } ?: "/search"
        val args=buildList {
            add("sourceVersionId=$version")
            if (type!=null && item!=null) add("item=$item")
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

internal enum class CollectionMenu(val label: String) {
    Filters("Фильтры"),
    Sources("Источники"),
}

@Composable
internal fun CollectionFilterMenu(kind:CollectionMenu,context:GameContext,index:Index?,type:Long?,controls:CatalogueControls,
                          local:Library?,allowLegacy:Boolean,original:ListSelection,term:String,action:Action,
                          apply:(ListSelection)->Unit,close:()->Unit) {
    val repo=LocalSpace.current.catalogue
    val sourceMenu=kind==CollectionMenu.Sources
    val facets=if (sourceMenu) emptyList() else controls.filters
    val grouped=if (sourceMenu) emptyList() else controls.groups
    val options=rememberRequest(repo,context,facets,local,allowLegacy) {
        if (facets.isEmpty()) emptyMap() else catalogueOptions(repo,context,facets,local,allowLegacy)
    }
    var selected by remember(kind,original) { mutableStateOf(original) }
    val link=selected.route(type,context.sourceVersionId,term)
    val count=if (sourceMenu) selected.books.size else selected.filterCount
    val books=index?.books.orEmpty()
    ShareActionMenu(close, anchor = ShareMenuAnchor.End, width = 352.dp, maxHeight = 620.dp,
        header = {
            Row(Modifier.fillMaxWidth().heightIn(min = Share.sizes.touch).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                ShareHeading(kind.label, Modifier.weight(1f))
                if (count > 0) ShareTextButton({
                    selected = if (sourceMenu) selected.copy(books = emptySet()) else
                        selected.copy(fields = JsonObject(emptyMap()), group = "")
                }) { Text("Сбросить") }
            }
        },
        footer = {
            FlowRow(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.End) {
                ShareTextButton(shareMenuExitAction(close)) { Text("Отмена") }
                ShareButton(shareMenuExitAction { apply(selected) },
                    enabled = selected != original && link.length <= 1024, busy = action.busy) {
                    Text("Применить")
                }
            }
        }) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Feedback(action)
            if (sourceMenu) {
                if (books.isEmpty()) ShareHint("В этой коллекции пока нет источников.")
                BookFilterSection(books, selected.books) { selected = selected.copy(books = it) }
            } else {
                if (grouped.isNotEmpty()) ChooseRow("Группировать",
                    listOf("" to "Без группировки") + grouped.map { it.path to it.name },
                    listOf(selected.group)) { selected = selected.copy(group = it) }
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
                if (grouped.isEmpty() && count == 0 && options.value?.values?.all { it.isEmpty() } == true)
                    ShareHint("В этой коллекции пока нет фильтров.")
            }
            if (link.length > 1024) ShareHint("Для ссылки выбрано слишком много значений.")
        }
    }
}

@Composable
internal fun ActiveFilters(context: GameContext, selection: ListSelection, controls: CatalogueControls,
                           index: Index?, local: Library?, allowLegacy:Boolean, quickPath:String?, apply: (ListSelection) -> Unit) {
    val repo = LocalSpace.current.catalogue
    val facets=controls.filters
    val visible=selection.fields.filterKeys { it!=quickPath }
    if (visible.isEmpty() && selection.books.isEmpty() && selection.group.isBlank()) return
    val active = facets.filter { it.path in visible }
    val options = rememberRequest(repo,context,active,local,allowLegacy) {
        catalogueOptions(repo,context,active,local,allowLegacy)
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (selection.size > 1) ShareTextButton({ apply(ListSelection.read("")) }) { Text("Сбросить все") }
        for (id in selection.books) {
            val book = index?.books?.find { it.id == id }
            val label = book?.code?.ifBlank { book.name } ?: "Книга №$id"
            ShareChip(true, { apply(selection.copy(books = selection.books - id)) }) { Text("$label  ×") }
        }
        for ((path, value) in visible) {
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
            val name = controls.groups.find { it.path == selection.group }?.name ?: selection.group
            ShareChip(true, { apply(selection.copy(group = "")) }) { Text("Группа · $name  ×") }
        }
    }
}
