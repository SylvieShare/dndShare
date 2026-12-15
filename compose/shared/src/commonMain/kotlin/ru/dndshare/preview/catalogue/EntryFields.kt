package ru.dndshare.preview.catalogue

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

private val numbers = setOf("int","integer","number","float","decimal")
private val choices = setOf("suggest","suggest_array","item","item_array","option_array","enum_array","enum","select")

private fun JsonObject.caption() = text("name").ifBlank { text("label").ifBlank { text("key") } }
private fun JsonObject.fixed() = get("readonly") == JsonPrimitive(true) || get("readOnly") == JsonPrimitive(true)
private fun JsonObject.children() = get("fields").arrayValue().filterIsInstance<JsonObject>()
private fun JsonObject.required() = get("required") == JsonPrimitive(true)
private fun JsonElement?.emptyField() = this == null || this == JsonNull || (this is JsonArray && isEmpty()) ||
    (this is JsonPrimitive && content.isBlank()) || (this is JsonObject && isEmpty())

internal fun validateForm(schema: List<JsonObject>,values: JsonObject,depth: Int = 0): String? {
    if (depth > 10) return null
    for (field in schema) {
        val key = field.text("key")
        if (key.isBlank() || field.fixed() || !field.isVisible(values)) continue
        val current = values[key]
        val kind = field.text("type")
        val name = field.caption()
        if (current.emptyField()) {
            if (field.required()) return "Заполните поле «$name»."
            continue
        }
        if (kind=="int_by_suggest") costIssue(current.objectValue())?.let { return it }
        if (kind in numbers) {
            val n = (current as? JsonPrimitive)?.doubleOrNull
            if (n == null || !n.isFinite() || current.jsonPrimitive.isString ||
                kind in setOf("int","integer") && current.jsonPrimitive.longOrNull == null)
                return "Проверьте число в поле «$name»."
            val minimum = field.text("min").toDoubleOrNull()
            val maximum = field.text("max").toDoubleOrNull()
            if (minimum != null && n < minimum || maximum != null && n > maximum)
                return "Число в поле «$name» выходит за допустимые границы."
        }
        if (kind in setOf("item","suggest","item_array","suggest_array")) {
            val refs = if (current is JsonArray) current else listOf(current)
            if (refs.any { ref -> runCatching { ref.referenceId() }.getOrNull()?.let { it>0 } != true })
                return "Выберите значение поля «$name»."
        }
        if (kind in setOf("object","object_array","speed_opt","blocks")) {
            for (row in if (current is JsonObject) listOf(current) else current.arrayValue().filterIsInstance<JsonObject>()) {
                validateForm(catalogueSpec(field).children(),row,depth+1)?.let { return it }
            }
        }
    }
    return null
}

private fun numeric(kind: String,value: String): JsonElement? {
    val clean = value.trim().replace(',','.')
    if (clean.isBlank()) return null
    val n = if (kind in setOf("int","integer")) clean.toLongOrNull()?.let(::JsonPrimitive)
        else clean.toDoubleOrNull()?.takeIf { it.isFinite() }?.let(::JsonPrimitive)
    return n ?: JsonPrimitive(clean)
}

@Composable
internal fun EntryFields(scope: FormScope,schema: List<JsonObject>,data: JsonObject,depth: Int,change: (JsonObject)->Unit) {
    if (depth>10) { ShareHint("Глубокая структура сохранится без изменений.");return }
    for (field in schema) {
        val name=field.text("key")
        if (name.isBlank() || !field.isVisible(data) || field.fixed()) continue
        key(name) {
            val value=data[name]
            val label=field.caption() + if (field.required()) " *" else ""
            val kind=field.text("type")
            fun put(next: JsonElement?) {
                change(if (next == null) JsonObject(data-name) else JsonObject(data+(name to next)))
            }
            when {
                kind=="bool" || kind=="boolean" -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label,Modifier.weight(1f))
                    ShareSwitch(value == JsonPrimitive(true) || value == JsonPrimitive(1),{ put(JsonPrimitive(it)) })
                }
                kind in setOf("object","object_array","speed_opt","blocks","int_by_suggest") ->
                    CompositeField(scope,catalogueSpec(field),value,label,depth,::put)
                kind=="text_array" && value.arrayValue().all { it is JsonPrimitive && it.isString } ->
                    StringsField(label,value.arrayValue().map { it.jsonPrimitive.content },::put)
                kind in choices -> ReferenceField(scope,field,value,label,::put)
                value is JsonObject || value is JsonArray -> ShareHint("$label · сохранится без изменений")
                kind in numbers -> {
                    var text by remember { mutableStateOf(data.text(name)) }
                    ShareLabeledField(text,{ text=it;put(numeric(kind,it)) },label)
                }
                kind == "description" -> DescriptionField(data.text(name),label) { put(JsonPrimitive(it)) }
                kind in setOf("string","text","textarea","color","url","dice","short_text") -> {
                    val multi = kind in setOf("textarea","text")
                    ShareField(data.text(name),{ typed ->
                        val stored = if (kind=="dice" && typed.toLongOrNull()!=null) JsonPrimitive(typed.toLong())
                            else JsonPrimitive(typed)
                        put(stored)
                    },Modifier.fillMaxWidth(),singleLine=!multi,minLines=if (multi) 3 else 1,maxLines=if (multi) 10 else 1,
                        label={ Text(label) })
                    if (kind=="text") LinkedRule(scope,name,data) { put(JsonPrimitive(it)) }
                }
                else -> ShareHint("$label · сохранится без изменений")
            }
            if (field.text("hint").isNotBlank()) ShareHint(field.text("hint"))
        }
    }
}

@Composable
private fun CompositeField(
    scope: FormScope,field: JsonObject,value: JsonElement?,label: String,depth: Int,put: (JsonElement?) -> Unit,
) {
    val multiple = field.text("type") == "object_array"
    val fields = field.children()
    val members = if (multiple) value.arrayValue() else listOfNotNull(value as? JsonObject)
    var expanded by remember { mutableStateOf(field.required()) }
    var remove by remember { mutableStateOf<Int?>(null) }
    ShareValueRow(label,(if (multiple) "${members.size} · " else "")+if (expanded) "Свернуть" else "Открыть",
        filled=true,onClick={ expanded=!expanded })
    if (!expanded) return
    if (fields.isEmpty()) { ShareHint("Для группы нет описания полей. Данные не изменятся.");return }
    val rows = if (!multiple && members.isEmpty()) listOf(buildJsonObject {}) else members
    for ((i,raw) in rows.withIndex()) {
        val item = raw as? JsonObject ?: continue
        key(i,rows.size) {
            var show by remember { mutableStateOf(!multiple || item.isEmpty()) }
            if (multiple) ShareValueRow(item.label().ifBlank { "Запись №" + (i+1) },
                if (show) "Свернуть" else "Поля",onClick={ show=!show })
            if (show) Column(Modifier.fillMaxWidth().padding(start=8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                EntryFields(scope,fields,item,depth+1) { changed ->
                    if (multiple) put(JsonArray(rows.toMutableList().apply { set(i,changed) })) else put(changed)
                }
                if ((multiple || !field.required()) && i in members.indices)
                    ShareTextButton({ remove=i }) { Text("Убрать запись",color=Share.colors.danger) }
            }
        }
    }
    if (multiple) ShareSecondaryButton({ put(JsonArray(rows + buildJsonObject {})) }) { Text("+ Добавить") }
    remove?.let { index ->
        ShareDialog(onDismissRequest={ remove=null },title={ ShareHeading("Убрать запись?") },text={ Text(label) },
            confirmButton={ ShareButton({
                put(if (multiple) JsonArray(rows.filterIndexed { i,_ -> i != index }) else null)
                remove=null
            },destructive=true) { Text("Убрать") } },
            dismissButton={ ShareTextButton({remove=null}) { Text("Отмена") } })
    }
}

private data class Choice(val key: String,val title: String,val value: JsonElement)

@Composable
private fun ReferenceField(
    scope: FormScope,field: JsonObject,value: JsonElement?,label: String,put: (JsonElement?) -> Unit,
) {
    val kind=field.text("type")
    val multiple=kind.endsWith("_array")
    val item=kind.startsWith("item")
    val dictionary=kind.startsWith("suggest")
    val rows=if (multiple) value.arrayValue() else listOfNotNull(value?.takeIf { it!=JsonNull })
    fun identity(ref: JsonElement) = if (ref is JsonObject) ref.text("id") else ref.jsonPrimitive.content
    val keys=rows.map(::identity)
    var selecting by remember { mutableStateOf(false) }
    val selected = remember(rows,scope) {
        rows.map {
            val id = identity(it)
            val word = if (dictionary) scope.names["word:" + field.text("suggest_id") + ":" + id] else scope.names[id]
            word ?: (it as? JsonObject)?.label()?.takeIf(String::isNotBlank) ?: id
        }
    }
    ShareValueRow(label,if (rows.isEmpty()) "Выбрать" else if (multiple) "Выбрано · " + rows.size else selected.first(),
        filled=true,onClick={ selecting=!selecting })
    if (!selecting) return
    var query by remember { mutableStateOf("") }
    val anyType = item && listOf("item_type","item_type_id","itemTypeId").all { field[it].referenceId() == null }
    if (anyType && scope.library == null) SearchField(query,"Найти запись") { query = it }
    val options = rememberRequest(field,scope,query) {
        val type = if (item) listOf("item_type","item_type_id","itemTypeId") else
            listOf("suggest_id","suggest_type_id","suggestTypeId")
        val id=type.firstNotNullOfOrNull { field[it].referenceId() }
        when {
            item -> {
                val list=scope.library?.filter(scope.game.sourceVersionId,id,"")
                    ?: if (id!=null) scope.catalogue.families(scope.game,setOf(id))
                        else { kotlinx.coroutines.delay(240); scope.catalogue.page(scope.game,null,query.trim(),null,0) }
                list.filterNot { it.hidden }.map { row ->
                    Choice(row.id.toString(),row.name,if (multiple) buildJsonObject { put("id",row.id) } else JsonPrimitive(row.id))
                }
            }
            dictionary && id!=null -> {
                val words=scope.library?.metadata?.suggests?.get(id.toString()) ?: scope.catalogue.dictionary(id)
                words.map { Choice(it.id.toString(),it.value,JsonPrimitive(it.id)) }
            }
            else -> field["options"].arrayValue().mapNotNull { option ->
                val data=option as? JsonObject
                val raw=(data?.get("value") ?: option) as? JsonPrimitive ?: return@mapNotNull null
                Choice(raw.content,data?.text("label").orEmpty().ifBlank { raw.content },raw)
            }
        }
    }
    Loaded(options) { list ->
        ChooseRow("Варианты",list.map { it.key to it.title },keys) { key ->
            val choice=list.first { it.key==key }
            if (multiple) put(JsonArray(if (key in keys) rows.filterNot { identity(it)==key } else rows+choice.value))
            else { put(choice.value);selecting=false }
        }
        for (row in rows) {
            val key=identity(row)
            val name=list.firstOrNull { it.key==key }?.title ?: scope.names[key] ?: key
            if (multiple || !field.required()) ShareTextButton({
                put(if (multiple) JsonArray(rows-row) else null)
            }) { Text("$name ×") }
        }
    }
}
