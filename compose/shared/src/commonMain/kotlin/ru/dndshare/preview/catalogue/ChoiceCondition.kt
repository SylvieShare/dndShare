package ru.dndshare.preview.catalogue

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal fun choiceOptions(choice:JsonObject, words:Map<String,List<Suggest>>):List<Pair<String,String>> {
    fun options(id:String) = words[id].orEmpty().map { it.id.toString() to it.value }
    return when (choice.text("source")) {
        "suggest" -> options(choice.text("from_suggest_id"))
        "suggest_union" -> choice["suggest_sources"].arrayValue().map { it.objectValue() }.flatMap { source ->
            options(source.text("suggest_id")).map { (id,label) ->
                (source.text("prefix")+":"+id) to (label+" · "+source.text("label"))
            }
        }
        else -> choice["options"].arrayValue().map { it.objectValue() }.map {
            it.text("value") to it.text("label").ifBlank { it.text("value") }
        }
    }
}

@Composable
internal fun ChoiceCondition(scope:FormScope, row:JsonObject, field:String, put:(JsonElement?)->Unit) {
    val choice = row.boundChoice(scope.root)
    val multi = field == "choice_values"
    val selected = if (multi) row[field].arrayValue().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        else listOf(row.text(field)).filter(String::isNotEmpty)
    val sources = choice?.get("suggest_sources").arrayValue().map { it.objectValue() }
    val ids = if (!multi) emptySet() else (sources.map { it.text("suggest_id") } + choice?.text("from_suggest_id"))
        .mapNotNull { it?.toLongOrNull() }.filter { it > 0 }.toSet()
    val words = rememberRequest(ids,scope.library) {
        val known = scope.library?.metadata?.suggests.orEmpty()
        val missing = ids.filterNot { it.toString() in known }.toSet()
        if (missing.isEmpty()) known else known + scope.catalogue.suggestions(missing)
    }
    val list = when (field) {
        "choice_key" -> scope.root["choices"].arrayValue().map { it.objectValue() }.filter { it.text("key").isNotBlank() }
            .map { it.text("key") to it.rowName().ifBlank { it.text("key") } }
        "choice_value_prefix" -> sources.map { it.text("prefix") to it.text("label") }
        else -> choiceOptions(choice ?: JsonObject(emptyMap()),words.value.orEmpty())
    }
    val labels = list.toMap()
    val options = list + selected.filterNot { it in labels }.map { it to "Недоступно · $it" } +
        if (!multi && selected.isNotEmpty()) listOf("" to "Снять условие") else emptyList()
    val title = when (field) {
        "choice_key" -> "Зависит от выбора игрока"
        "choice_value_prefix" -> "Какая часть выбора"
        else -> "При каких ответах"
    }
    if (words.failure!=null) ShareTextButton({words.retry()}) { Text("Повторить загрузку вариантов") }
    if (options.isEmpty()) {
        ShareHint(if (field=="choice_key") "Для условия добавьте выбор игрока." else if (words.loading) "Загрузка…" else "Варианты пока не заданы.")
        return
    }
    fun store(next:List<String>) = put(if (next.isEmpty()) null else JsonArray(next.map(::JsonPrimitive)))
    ChooseRow(title,options,selected) { id ->
        if (multi) store(if (id in selected) selected-id else selected+id)
        else put(id.takeIf(String::isNotEmpty)?.let(::JsonPrimitive))
    }
    if (multi) {
        if (selected.isEmpty()) ShareHint("Подходит любой ответ.")
        else FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            for (id in selected) ShareChip(true,{store(selected-id)}) { Text((labels[id] ?: id)+"  ×") }
        }
    }
}
