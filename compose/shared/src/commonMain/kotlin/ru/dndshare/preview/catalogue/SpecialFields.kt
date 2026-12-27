package ru.dndshare.preview.catalogue

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal fun costIssue(value:JsonObject):String? {
    fun amount(k:String)=(value[k] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() && it>=0 }
    val range="min" in value || "max" in value
    if (range) {
        val low=amount("min")
        val high=amount("max")
        if (low==null || high==null) return "Заполните обе границы цены неотрицательными числами."
        if (high<low) return "Верхняя граница цены меньше нижней."
    }
    if (value["value"]!=null && value["value"]!=JsonNull && amount("value")==null) return "Проверьте точную цену."
    if (!range && amount("value")==null) return if (value["suggest_id"].referenceId()!=null) "Укажите цену или диапазон." else null
    if ((value["suggest_id"].referenceId() ?: 0L)<=0) return "Укажите валюту цены."
    return null
}

internal fun catalogueSpec(field:JsonObject):JsonObject {
    val type=field.text("type")
    fun part(k:String,name:String,kind:String)=buildJsonObject {
        put("key",k);put("name",name);put("type",kind)
        if (kind in listOf("int","float")) put("min",0)
        if (kind=="suggest") put("suggest_id",field["suggest_type_id"].referenceId() ?: field["suggest_id"].referenceId() ?: 17L)
    }
    val parts=when(type){
        "speed_opt" -> listOf(part("name","Способ","string"),part("value","Скорость, фт.","int"))
        "blocks" -> listOf(part("name","Название","string"),part("value","Описание и правила","description"))
        "int_by_suggest" -> buildList {
            add(part("value","Точная цена","float"))
            if (field["allow_range"]==JsonPrimitive(true)) {
                add(part("min","От","float"))
                add(part("max","До","float"))
            }
            add(part("suggest_id","Валюта","suggest"))
        }
        else -> return field
    }
    return JsonObject(field+mapOf("type" to JsonPrimitive(if (type=="int_by_suggest") "object" else "object_array"),
        "fields" to JsonArray(parts)))
}

@Composable
internal fun StringsField(label:String,values:List<String>,put:(JsonElement?)->Unit) {
    fun update(next:List<String>) {
        put(if(next.isEmpty()) null else JsonArray(next.map(::JsonPrimitive)))
    }
    ShareHint(label)
    for((i,value) in values.withIndex()) key(i,values.size) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            ShareField(value,{ next->update(values.toMutableList().apply { set(i,next) }) },
                Modifier.weight(1f),singleLine=true,label={Text("Значение ${i+1}")})
            ShareTextButton({update(values.filterIndexed { j,_->i!=j })}) { Text("Убрать") }
        }
    }
    ShareTextButton({update(values+"")}) { Text("+ Значение") }
}

private val ruleKeys=mapOf("requires_damage_key" to "weapon_damage","weapon_damage_key" to "weapon_damage","resource_key" to "resource",
    "resource_pool_key" to "resource_pool","status_effect_code" to "status","choice_key" to "choice",
    "unique_choice_key" to "choice","depends_on_choice" to "choice","casting_ability_choice_key" to "choice",
    "status_effect_key" to "effect_link")

@Composable
internal fun LinkedRule(scope:FormScope,field:String,row:JsonObject,select:(String)->Unit) {
    val kind=ruleKeys[field] ?: return
    var open by remember { mutableStateOf(false) }
    ShareTextButton({open=!open}) { Text(if (open) "Свернуть связи" else "Выбрать связанную запись") }
    if (open) {
        val source=if (field=="choice_key") row["source_item_id"].referenceId() ?: 0L else 0L
        val remote=kind in setOf("resource_pool","status") || kind=="choice" && source>0 && source!=scope.itemId
        val bucket=when(kind) {
            "resource" -> "use_resources"
            "resource_pool" -> "class_resources"
            "choice" -> "choices"
            "effect_link" -> "status_effects"
            else -> kind
        }
        var term by remember { mutableStateOf("") }
        SearchField(term,"Ключ или название") {term=it}
        val own=if (source==0L || source==scope.itemId) scope.root[bucket].arrayValue().filterIsInstance<JsonObject>()
            .filter { it.text("key").isNotBlank() && listOf("title","label","text","key").any { k->it.text(k).contains(term,true) } }
            else emptyList()
        @Composable fun entries(rows:List<JsonObject>) {
            for (record in rows) {
                val key=record.text("key")
                val title=listOf("title","label","text","itemName").firstNotNullOfOrNull { record.text(it).takeIf(String::isNotBlank) } ?: key
                ShareValueRow(title,key,filled=true,onClick={select(key);open=false})
            }
        }
        entries(own)
        if(remote) {
            var offset by remember(term,source) { mutableIntStateOf(0) }
            val request=rememberRequest(scope.catalogue,scope.itemId,source,kind,term,offset) {
                if (term.isNotBlank()) delay(250)
                scope.catalogue.ruleReferences(kind,term,source,scope.itemId,offset)
            }
            Loaded(request) { rows->
                entries(rows)
                if (rows.isEmpty() && own.isEmpty()) ShareHint("Нет подходящих связей.")
                Row {
                    if(offset>0) ShareTextButton({offset-=40}) { Text("Назад") }
                    if(rows.size==40) ShareTextButton({offset+=40}) { Text("Ещё") }
                }
            }
        } else if (own.isEmpty()) ShareHint("Задайте ключ связи в текущей записи.")
    }
}
