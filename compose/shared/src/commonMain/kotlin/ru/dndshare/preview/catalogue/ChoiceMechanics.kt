package ru.dndshare.preview.catalogue

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

internal fun choiceVisible(path:String,row:JsonObject):Boolean {
    val source = row.text("source").ifBlank { "inline" }
    val spells = source=="item" && row["from_item_type_id"].referenceId()==5L
    return when (path) {
        "choices.item_filter","choices.item_filter_from_choice" -> source=="item" && (row["from_item_type_id"].referenceId() ?: 0)>0
        "choices.grant_spells" -> spells
        "choices.casting_ability","choices.casting_ability_choice_key","choices.slotless","choices.cast_level" ->
            spells && row["grant_spells"]==JsonPrimitive(true)
        "choices.ability_bonus" -> source=="suggest" && row["from_suggest_id"].referenceId()==16L
        "choices.exclude_rank","choices.requires_proficiency","choices.grant_proficiency" -> source in setOf("suggest","suggest_union")
        "prereq.min_stats_mode" -> row["min_stats"].arrayValue().size>1
        else -> true
    }
}

private val grantFields = setOf("casting_ability","casting_ability_choice_key","slotless","cast_level")
private val itemFields = grantFields + setOf("grant_spells","item_filter","item_filter_from_choice")
internal fun choiceChange(path:String, value:JsonElement?, next:MutableMap<String,JsonElement>) {
    when (path) {
        "choices.source" -> next.keys.removeAll(itemFields + setOf("options","from_suggest_id","suggest_sources",
            "from_item_type_id","requires_proficiency","exclude_rank","ability_bonus","grant_proficiency"))
        "choices.from_item_type_id" -> next.keys.removeAll(itemFields)
        "choices.from_suggest_id" -> next.remove("ability_bonus")
        "choices.grant_spells" -> if (value!=JsonPrimitive(true)) next.keys.removeAll(grantFields)
        "choices.casting_ability" -> if (value!=null) next.remove("casting_ability_choice_key")
        "choices.casting_ability_choice_key" -> if (value!=null) next.remove("casting_ability")
    }
}

internal fun dictionarySource(id:Long,title:String) = buildJsonObject {
    put("suggest_id",id)
    put("label",title)
    put("prefix",when(id) {
        15L -> "skill"
        5L -> "tool"
        3L -> "armor"
        4L -> "weapon"
        6L -> "language"
        else -> "dictionary_$id"
    })
}

internal fun choicePaths(fields:List<JsonObject>,prefix:String="",parent:String=""):Map<String,JsonObject> = buildMap {
    for (field in fields) {
        val key=field.text("key")
        if (key.isBlank()) continue
        val path = if (prefix.isBlank()) key else "$prefix.$key"
        val title = listOf(parent,field.captionFor(key)).filter(String::isNotBlank).joinToString(" · ")
        when (field.text("type")) {
            "object","object_array" -> putAll(choicePaths(field.children(),path,title))
            "int","float","select","suggest","suggest_array","bool","boolean","item","text" ->
                put(path,JsonObject(field + ("name" to JsonPrimitive(title))))
        }
    }
}

internal fun choiceIssue(data:JsonObject):String? {
    val prereq = data["prereq"].objectValue()
    for (stat in prereq.objectRows("min_stats")) {
        if ((stat["ability"].referenceId() ?: 0L) !in 1L..6L || stat.text("value").toIntOrNull()==null)
            return "Требования · выберите характеристику и её минимум."
    }
    if (prereq["min_level"]?.let { it!=JsonNull }==true && prereq["min_level"].number() !in 1..20)
        return "Требования · укажите уровень от 1 до 20."
    for (grant in data.objectRows("granted_spells")) {
        if ((grant["spell"].referenceId() ?: 0L)<=0L) return "Дарованные заклинания · выберите заклинание."
        if (grant["cast_level"]?.let { it!=JsonNull }==true && grant["cast_level"].number(-1) !in 0..9)
            return "Дарованные заклинания · укажите круг от 0 до 9."
    }
    val rows = data.objectRows("choices")
    val byKey = rows.associateBy { it.text("key") }
    if (byKey.size!=rows.size) return "Ключи выборов должны различаться."
    val complete = mutableSetOf<String>()
    val visiting = mutableSetOf<String>()
    fun visit(key:String):String? {
        if (key in complete) return null
        val row = byKey[key] ?: return "Связанный выбор «$key» не найден."
        if (!visiting.add(key)) return "Циклическая зависимость у выбора «$key»."
        for (ref in choiceDependencies(row) + row.text("casting_ability_choice_key")) {
            if (ref.isNotBlank()) visit(ref)?.let { return it }
        }
        visiting.remove(key)
        complete.add(key)
        return null
    }
    for ((i,row) in rows.withIndex()) {
        val label = "Выбор №" + (i+1) + " · "
        val key = row.text("key")
        if (key.isBlank()) return label + "укажите ключ."
        if (row["count"].number(1)<1) return label + "укажите положительное количество."
        val quantity = row["count"].number(1)
        when (row.text("source")) {
            "inline","" -> {
                val options = row.objectRows("options")
                if (options.isEmpty() || options.any { it.text("label").isBlank() || it.text("value").isBlank() })
                    return label + "заполните названия и ключи вариантов."
                if (options.map { it.text("value") }.distinct().size!=options.size) return label + "ключи вариантов повторяются."
                if (options.size<quantity) return label + "вариантов меньше, чем нужно выбрать."
            }
            "suggest" -> if ((row["from_suggest_id"].referenceId() ?: 0L)<=0L) return label + "выберите словарь."
            "suggest_union" -> {
                val sources = row.objectRows("suggest_sources")
                if (sources.isEmpty() || sources.any { (it["suggest_id"].referenceId() ?: 0L)<=0 || it.text("prefix").isBlank() } ||
                    sources.distinctBy { it.text("prefix") }.size!=sources.size) return label + "проверьте словари и префиксы."
            }
            "item" -> {
                if ((row["from_item_type_id"].referenceId() ?: 0L)<=0L) return label + "выберите коллекцию."
                val dynamic = row["item_filter_from_choice"] as? JsonObject
                if (dynamic!=null && (dynamic.text("path").isBlank() || dynamic.text("choice_key").isBlank()))
                    return label + "выберите источник и поле фильтра."
                if (row["item_filter"].objectValue().values.any { it==JsonNull || it is JsonPrimitive && it.content.isBlank() })
                    return label + "заполните значение фильтра."
                if (row["cast_level"]?.let { it!=JsonNull }==true && row["cast_level"].number(-1) !in 0..9)
                    return label + "укажите круг от 0 до 9."
            }
        }
        visit(key)?.let { return it }
    }
    return null
}
