package ru.dndshare.preview.catalogue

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

internal val choiceControls=setOf("choices.from_suggest_id","choices.from_item_type_id","choices.suggest_sources",
    "choices.depends_on_choice","choices.casting_ability_choice_key","choices.item_filter_from_choice","choices.item_filter",
    "choices.exclude_rank","unique_choice_key")

@Composable
private fun NamedOption(label:String, options:List<Pair<String,String>>, current:String, clear:Boolean=true, pick:(String)->Unit) {
    val list = options.toMutableList()
    if (current.isNotBlank() && list.none { it.first==current }) list.add(current to "Недоступно · $current")
    if (clear && current.isNotBlank()) list.add("" to "Снять выбор")
    ChooseRow(label,list,listOf(current),pick)
}

@Composable
internal fun ChoiceControl(scope:FormScope,path:String,row:JsonObject,put:(JsonElement?)->Unit) {
    val field=path.substringAfterLast('.')
    val value=row.text(field)
    val types=scope.index?.types ?: scope.library?.metadata?.types.orEmpty()
    val words=scope.index?.dictionaries ?: scope.library?.metadata?.suggestTypes.orEmpty()
    val choices=scope.root.objectRows("choices").filter { it.text("key").isNotBlank() &&
        (path=="unique_choice_key" || it.text("key")!=row.text("key")) }.map {
        it.text("key") to it.text("text").ifBlank { it.text("key") }
    }
    when(path) {
        "choices.from_item_type_id" -> NamedOption("Коллекция",types.map { it.id.toString() to it.name },value,false) {
            put(JsonPrimitive(it.toLong()))
        }
        "choices.from_suggest_id" -> NamedOption("Словарь",words.map { it.id.toString() to it.name },value,false) {
            put(JsonPrimitive(it.toLong()))
        }
        "choices.suggest_sources" -> {
            val rows=row.objectRows(field)
            val ids=rows.map { it.text("suggest_id") }
            fun remove(id:String) = put(JsonArray(rows.filterNot { it.text("suggest_id")==id }))
            ChooseRow("Словари",words.map { it.id.toString() to it.name },ids) { id ->
                if (id in ids) remove(id)
                else put(JsonArray(rows+dictionarySource(id.toLong(),words.first { it.id.toString()==id }.name)))
            }
            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                for (entry in rows) ShareChip(true,{remove(entry.text("suggest_id"))}) {
                    Text(entry.text("label").ifBlank { entry.text("prefix") } + " ×")
                }
            }
        }
        "choices.exclude_rank" -> NamedOption("Исключить",listOf("1" to "Уже освоенные","2" to "С компетентностью"),value) {
            put(it.toIntOrNull()?.let(::JsonPrimitive))
        }
        "choices.item_filter","choices.item_filter_from_choice" -> {
            val type=types.find { it.id==row["from_item_type_id"].referenceId() }
            val paths=remember(type) { choicePaths(type?.fields.arrayValue().filterIsInstance<JsonObject>()) }
            if (path=="choices.item_filter") ChoiceFilter(scope,row,paths,put)
            else {
                val filter=row[field] as? JsonObject
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("Фильтровать по ответу",Modifier.weight(1f))
                    ShareSwitch(filter!=null,{put(if (it) JsonObject(emptyMap()) else null)})
                }
                if (filter!=null) {
                    NamedOption("Связанный выбор",choices,filter.text("choice_key"),false) {
                        put(JsonObject(filter+("choice_key" to JsonPrimitive(it))))
                    }
                    NamedOption("Поле для сравнения",paths.map { it.key to it.value.text("name") },filter.text("path"),false) {
                        put(JsonObject(filter+("path" to JsonPrimitive(it))))
                    }
                }
            }
        }
        else -> {
            val label=when(path) {
                "choices.depends_on_choice" -> "Сначала завершить выбор"
                "unique_choice_key" -> "Уникальный выбор"
                else -> "Характеристика из выбора"
            }
            if (choices.isNotEmpty() || value.isNotBlank()) NamedOption(label,choices,value) {
                put(it.takeIf(String::isNotBlank)?.let(::JsonPrimitive))
            }
        }
    }
}

@Composable
private fun ChoiceFilter(scope:FormScope,row:JsonObject,paths:Map<String,JsonObject>,put:(JsonElement?)->Unit) {
    val raw=row["item_filter"]
    val values=remember(raw) { choiceFilter(buildJsonObject { if (raw!=null) put("item_filter",raw) },JsonObject(emptyMap())).orEmpty() }
    var removing by remember { mutableStateOf<String?>(null) }
    fun set(path:String,value:JsonElement) = put(JsonObject(values+(path to value)))
    if (values.isEmpty() && raw is JsonPrimitive && raw!=JsonNull && raw.content.isNotBlank() && raw.content.trim()!="{}") {
        ShareHint("Фильтр другого формата сохранится без изменений.")
        return
    }
    for ((path,value) in values) key(path) {
        val spec=paths[path]
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(spec?.text("name") ?: path,Modifier.weight(1f))
            ShareTextButton({removing=path}) { Text("Убрать",color=Share.colors.danger) }
        }
        val type=when {
            value is JsonArray && spec?.dictionaryId()!=null -> "suggest_array"
            value is JsonArray -> "text_array"
            spec?.text("type")=="suggest_array" -> "suggest"
            else -> spec?.text("type") ?: "text"
        }
        val field=JsonObject((spec.orEmpty()-setOf("show_on","readonly","readOnly","required","hint"))+mapOf(
            "key" to JsonPrimitive("value"), "name" to JsonPrimitive("Допустимое значение"),"type" to JsonPrimitive(type)))
        val branch=remember(path) { EntryBranch("filter") }
        EntryFields(scope,listOf(field),JsonObject(mapOf("value" to value)),1,branch) {
            set(path,it["value"] ?: JsonNull)
        }
    }
    val available=paths.filterKeys { it !in values }
    if (available.isNotEmpty()) ChooseRow("Добавить условие",available.map { it.key to it.value.text("name") },emptyList()) {
        val kind=available[it]?.text("type")
        set(it,if (kind=="bool" || kind=="boolean") JsonPrimitive(false) else JsonNull)
    }
    removing?.let { path ->
        ShareDialog(onDismissRequest={removing=null},title={ShareHeading("Убрать условие?")},
            text={Text(paths[path]?.text("name") ?: path)},confirmButton={ShareButton({
                put(if (values.size==1) null else JsonObject(values-path))
                removing=null
            },destructive=true) {Text("Убрать")}},dismissButton={ShareTextButton({removing=null}) {Text("Отмена")}})
    }
}

internal val namedReferences = setOf("weapon_uses.steps.save.ability","weapon_uses.steps.damage_type",
    "selected_target.damage.damage_type","max_use_stat","use_resources.max_use_stat","usable.spell",
    "usable.status_effects.effect","usable.choices.status_effects.effect","granted_spells.spell","granted_spells.ability","choices.casting_ability",
    "choices.options.casting_ability","prereq.min_stats.ability","prereq.armor_prof")

@Composable
internal fun ProfileReference(scope:FormScope,field:JsonObject,label:String,value:JsonElement?,put:(JsonElement?)->Unit) {
    val item = field.text("type")=="item"
    val multi = field.text("type")=="suggest_array"
    val type = if (item) listOf("item_type","item_type_id","itemTypeId").firstNotNullOfOrNull { field[it].referenceId() }
        else field.dictionaryId()
    if (type==null) { ShareHint("$label · источник не задан");return }
    val request=rememberRequest(scope.library,scope.game,scope.catalogue,type,item) {
        if (item) {
            val rows=scope.library?.filter(scope.game.sourceVersionId,type,"") ?: scope.catalogue.families(scope.game,setOf(type))
            rows.filterNot { it.hidden }.map { it.id.toString() to it.name }
        } else {
            val rows=scope.library?.metadata?.suggests?.get(type.toString()) ?: scope.catalogue.dictionary(type)
            rows.map { it.id.toString() to it.value }
        }
    }
    Loaded(request) { rows ->
        val selected = if (multi) value.arrayValue() else listOfNotNull(value)
        val ids=selected.mapNotNull { it.referenceId()?.toString() }
        val choices=rows.toMutableList()
        for (id in ids) if (rows.none { it.first==id }) choices.add(id to "Недоступно · $id")
        if (!multi && ids.isNotEmpty() && field["required"]!=JsonPrimitive(true)) choices.add("" to "Снять выбор")
        fun remove(id:String) = put(JsonArray(selected.filterNot { it.referenceId()?.toString()==id }))
        ChooseRow(label,choices,ids) { id ->
            val number=id.toLongOrNull()
            if (item && number!=null) scope.pickedNames[id]=choices.first { it.first==id }.second
            when {
                number==null -> put(null)
                multi && id in ids -> remove(id)
                multi -> put(JsonArray(selected+JsonPrimitive(number)))
                item && field.text("reference_shape")=="object" -> put(buildJsonObject { put("id",number) })
                else -> put(JsonPrimitive(number))
            }
        }
        if (multi && ids.isNotEmpty()) FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            for (id in ids) ShareChip(true,{remove(id)}) { Text(choices.first { it.first==id }.second+" ×") }
        }
    }
}
