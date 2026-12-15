package ru.dndshare.preview.catalogue

import androidx.compose.foundation.layout.*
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
                          local:Library?,original:ListSelection,term:String,close:()->Unit) {
    val nav=LocalNav.current
    val repo=LocalSpace.current.catalogue
    val options=rememberRequest(context,facets,local) { catalogueOptions(repo,context,facets,local) }
    var selected by remember { mutableStateOf(original) }
    val link=selected.route(type,context.sourceVersionId,term)
    val grouped=facets.filter { it.grouped }
    ShareDialog(onDismissRequest=close,title={ ShareHeading("Фильтры") },text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            if (grouped.isNotEmpty()) ChooseRow("Группировать",listOf("" to "Без группировки")+grouped.map { it.path to it.name },
                listOf(selected.group)) { selected=selected.copy(group=it) }
            if (!index?.books.isNullOrEmpty()) {
                ShareHint("Книги")
                FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    for (book in index.books) {
                        val checked=book.id in selected.books
                        ShareChip(checked,{
                            selected=selected.copy(books=if(checked) selected.books-book.id else selected.books+book.id)
                        }) { Text(book.name) }
                    }
                }
            }
            Loaded(options) { values ->
                for(field in facets) {
                    val items=values[field.path].orEmpty()
                    if(items.isEmpty()) continue
                    ShareHint(field.name)
                    val current=selected.fields[field.path]
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        for((v,label) in items) {
                            val list=current as? JsonArray ?: JsonArray(emptyList())
                            val checked=if(field.logical) v==current else list.any { it.jsonPrimitive.content==v.content }
                            ShareChip(checked,{
                                val result=selected.fields.toMutableMap()
                                if(field.logical){
                                    if(checked) result.remove(field.path) else result[field.path]=v
                                }else{
                                    val next=if (checked) list.filterNot { it.jsonPrimitive.content==v.content } else list+v
                                    if(next.isEmpty()) result.remove(field.path) else result[field.path]=JsonArray(next)
                                }
                                selected=selected.copy(fields=JsonObject(result))
                            }) { Text(label) }
                        }
                    }
                }
            }
            if (selected.size>0) ShareTextButton({ selected=ListSelection.read("") }) { Text("Сбросить все") }
            if (link.length>1024) ShareHint("Для ссылки выбрано слишком много значений.")
        }
    },confirmButton={
        ShareButton({close();nav.replace(link)},enabled=link.length<=1024) { Text("Применить") }
    },dismissButton={ShareTextButton(close) { Text("Отмена") }})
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
