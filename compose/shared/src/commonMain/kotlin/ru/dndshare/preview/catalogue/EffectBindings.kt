package ru.dndshare.preview.catalogue

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

private val derivedLabels = mapOf(
    "armor_bonus" to "Бонус к КД", "armor_minimum" to "Минимальный КД", "speed_bonus" to "Бонус скорости",
    "check_bonus" to "Бонус проверки", "skill_bonus" to "Бонус навыка", "save_bonus" to "Бонус спасброска",
    "weapon_attack_bonus" to "Бонус к атаке", "weapon_damage_bonus" to "Бонус к урону",
    "speed_multiplier" to "Множитель скорости", "ability_minimum" to "Минимальная характеристика",
    "ability_bonus" to "Бонус к характеристике",
)

internal fun effectParameters(data: JsonObject?, stored: List<JsonElement>): Map<String,String> {
    val labels = linkedMapOf<String,MutableSet<String>>()
    fun add(key:String,title:String) { if (key.isNotBlank()) labels.getOrPut(key) { linkedSetOf() }.add(title) }
    fun visit(node:JsonElement?) {
        when (node) {
            is JsonObject -> {
                val label = node.text("label")
                add(node.text("value_parameter"),label.ifBlank { derivedLabels[node.text("kind")] ?: "Значение эффекта" })
                add(node.text("dice_count_parameter"),if (label.isBlank()) "Число костей урона" else "Число костей · $label")
                node.values.forEach(::visit)
            }
            is JsonArray -> node.forEach(::visit)
            else -> Unit
        }
    }
    visit(data)
    for (row in stored) {
        val key = row.objectValue().text("key")
        if (key !in labels) add(key,key)
    }
    return labels.mapValues { it.value.joinToString(" / ") }
}

internal fun bindingSource(previous: JsonObject, key:String, source:String): JsonObject {
    val next = previous.toMutableMap()
    next["key"] = JsonPrimitive(key)
    next["source"] = JsonPrimitive(source)
    if (source == "scaling_value" || source == "fixed") next.keys.removeAll(setOf("step","multiplier","minimum","maximum"))
    if (source == "scaling_value") next.remove("value")
    if (source == "fixed" && next["value"] in listOf(null,JsonNull)) next["value"] = JsonPrimitive(0)
    return JsonObject(next)
}

@Composable
internal fun EffectBindings(scope:FormScope, row:JsonObject, field:JsonObject, depth:Int, branch:EntryBranch, put:(JsonElement?)->Unit) {
    val id = row["effect"].referenceId() ?: return
    val current = row["parameter_bindings"].arrayValue()
    val effect = rememberRequest(id,scope.library,scope.catalogue) {
        scope.library?.entries?.get(id) ?: scope.catalogue.item(id)
    }
    val parameters = remember(effect.value,current) { effectParameters(effect.value?.data,current) }
    val sources = field.children().firstOrNull { it.text("key") == "source" }
        ?.get("options").arrayValue().map { it.objectValue() }.map { it.text("value") to it.text("label") }
    if (effect.loading) ShareHint("Загрузка параметров…")
    effect.failure?.let { ShareTextButton({ effect.retry() }) { Text("Повторить загрузку параметров") } }
    for ((name,label) in parameters) key(id,name) {
        val index = current.indexOfFirst { it.objectValue().text("key") == name }
        val binding = current.getOrNull(index).objectValue()
        val source = binding.text("source")
        fun store(value:JsonObject?) {
            val result = current.toMutableList()
            if (value == null) { if (index >= 0) result.removeAt(index) }
            else if (index >= 0) result[index] = value else result.add(value)
            put(if (result.isEmpty()) null else JsonArray(result))
        }
        val options = listOf("" to "По умолчанию") + sources +
            if (source.isNotBlank() && sources.none { it.first == source }) listOf(source to source) else emptyList()
        ChooseRow(label,options,listOf(source)) { selected ->
            if (selected != source) store(if (selected.isEmpty()) null else bindingSource(binding,name,selected))
        }
        if (source != "" && source != "scaling_value") {
            val fields = field.children().filter { it.text("key") in setOf("value","step","multiplier","minimum","maximum") &&
                (source != "fixed" || it.text("key") == "value") }
            key(source) { EntryFields(scope,fields,binding,depth+1,branch,change=::store) }
        }
    }
}
