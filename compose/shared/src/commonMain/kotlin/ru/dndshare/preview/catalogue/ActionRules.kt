package ru.dndshare.preview.catalogue

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

internal enum class Spend(val label: String) {
    None("Без расхода"), Self("Основной ресурс"), Resource("Ресурс способности"), Pool("Общий ресурс класса")
}

internal data class RuleTarget(val owner: Long, val source: String, val key: String, val title: String, val block: String, val valueId: String = "") {
    companion object {
        fun read(row: JsonObject) = RuleTarget(row.text("itemId").toLongOrNull() ?: 0L,
            row.text("itemName"),row.text("key"),row.text("title"),row.text("block"),row.text("valueId"))
    }
}

internal fun JsonObject.hasMainResource() = this["initial_charges"] is JsonObject ||
    listOf("max_use","max_use_stat","max_use_level_multiplier").any { this[it] != null && this[it] != JsonNull } ||
    listOf("max_use_scaling","manual_size").any { text(it) == "true" }

internal fun JsonObject.spend(): Spend = when {
    text("resource_pool_key").isNotBlank() -> Spend.Pool
    text("resource_key").isNotBlank() || (this["resource_item_id"].referenceId() ?: 0) > 0 -> Spend.Resource
    text("uses_resource") !in setOf("true","1") -> Spend.None
    "resource_pool_key" in this -> Spend.Pool
    "resource_key" in this -> Spend.Resource
    else -> Spend.Self
}

internal fun JsonObject.withSpend(mode: Spend, target: RuleTarget? = null, owner: Long = 0): JsonObject {
    val next = this - setOf("resource_key","resource_pool_key","resource_item_id","resource_cost")
    val local = target == null || target.owner == 0L || target.owner == owner
    return buildJsonObject {
        next.forEach { (k,v) -> put(k,v) }
        put("uses_resource",mode != Spend.None)
        if (mode != Spend.None) put("resource_cost",this@withSpend["resource_cost"]?.takeUnless { it == JsonNull } ?: JsonPrimitive(1))
        if (mode == Spend.Pool) put("resource_pool_key",target?.key.orEmpty())
        if (mode == Spend.Resource && !(target != null && local && target.key.isEmpty())) {
            put("resource_key",target?.key.orEmpty())
            if (!local) put("resource_item_id",requireNotNull(target).owner)
        }
    }
}

internal fun actionIssue(action: JsonObject, owner: JsonObject): String? {
    if (action.text("title").isBlank()) return "Укажите название действия."
    if (action.text("action_type") == "timed") {
        val time = action["time"].objectValue()
        when (time.text("kind")) {
            "" -> return "Укажите время выполнения."
            "rounds","minutes","hours","days" -> if ((time.text("value").toIntOrNull() ?: 0) <= 0)
                return "Укажите положительное целое время."
            "custom" -> if (time.text("text").isBlank()) return "Укажите своё время выполнения."
        }
    }
    val mode = action.spend()
    when (mode) {
        Spend.Self -> if (!owner.hasMainResource()) return "Задайте основной ресурс или выберите другой источник."
        Spend.Resource -> if (action.text("resource_key").isBlank() && (action["resource_item_id"].referenceId() ?: 0) <= 0)
            return "Выберите ресурс способности."
        Spend.Pool -> if (action.text("resource_pool_key").isBlank()) return "Выберите общий ресурс класса."
        Spend.None -> Unit
    }
    if (mode != Spend.None && (action.text("resource_cost").toIntOrNull() ?: -1) < 0)
        return "Укажите неотрицательный расход."
    if (action.text("target_kind") == "weapon" && action.text("status_effect_code").isBlank())
        return "Выберите эффект для оружия."
    for (entry in action["menu_effects"].arrayValue().filterIsInstance<JsonObject>()) {
        if (entry.text("title").isBlank() || entry.text("kind") != "adjust_counter" ||
            entry.text("value_id").isBlank() || entry.text("counter_key").isBlank())
            return "Укажите название и изменяемый показатель пункта меню."
        val min = entry.text("min").toDoubleOrNull()
        val max = entry.text("max").toDoubleOrNull()
        if (min != null && max != null && min > max) return "Минимум показателя больше максимума."
    }
    return null
}

internal fun ruleTargets(kind: String, id: Long, name: String, data: JsonObject): List<RuleTarget> = buildList {
    if (kind == "widget") {
        for (panel in data.objectRows("sheet_widgets")) {
            if (panel.text("kind")!="note" && panel.text("key").isNotBlank())
                add(RuleTarget(id,name,panel.text("key"),panel.rowName().ifBlank { panel.text("key") },"Панель листа"))
        }
        return@buildList
    }
    if (kind == "status") {
        val code = data.text("code")
        if (code.isNotBlank()) add(RuleTarget(id,name,code,name,"Эффект"))
        return@buildList
    }
    if (kind == "counter") {
        for (action in data["feature_actions"].arrayValue()) {
            for (counter in action.objectValue()["menu_effects"].arrayValue().filterIsInstance<JsonObject>()) {
                if (counter.text("kind") == "adjust_counter" && counter.text("counter_key").isNotBlank() &&
                    counter.text("value_id").isNotBlank())
                    add(RuleTarget(id,name,counter.text("counter_key"),counter.rowName().ifBlank { name },
                        "Показатель",counter.text("value_id")))
            }
        }
        return@buildList
    }
    val pool = kind == "resource_pool"
    if (!pool && data.hasMainResource()) add(RuleTarget(id,name,"",name,"Основной ресурс"))
    for (entry in data[if (pool) "class_resources" else "use_resources"].arrayValue().filterIsInstance<JsonObject>()) {
        val key = entry.text("key")
        if (key.isNotBlank()) add(RuleTarget(id,name,key,entry.rowName().ifBlank { key },
            if (pool) "Ресурс класса" else "Отдельный ресурс"))
    }
}

/** Ignore moves, deletes and ambiguous renames. Only rewrite references owned by this item. */
internal fun followRuleRename(before: JsonObject, after: JsonObject, bucket: String, owner: Long): JsonObject {
    if (bucket !in setOf("weapon_damage","use_resources","status_effects","choices","confirmed_uses")) return after
    fun keys(data: JsonObject) = data[bucket].arrayValue().map { it.objectValue().text("key") }
    val old = keys(before)
    val next = keys(after)
    if (old.size != next.size) return after
    val index = old.indices.singleOrNull { old[it] != next[it] } ?: return after
    val from = old[index]
    val to = next[index]
    if (from.isBlank() || to.isBlank() || old.count { it == from } != 1 || next.count { it == to } != 1) return after
    val result = after.toMutableMap()
    fun rewrite(section: String, field: String, accepts: (JsonObject) -> Boolean = { true }) {
        val rows = result[section] as? JsonArray ?: return
        result[section] = JsonArray(rows.map { row ->
            if (row is JsonObject && row.text(field) == from && accepts(row)) JsonObject(row + (field to JsonPrimitive(to))) else row
        })
    }
    when (bucket) {
        "choices" -> {
            rewrite("choices","depends_on_choice")
            rewrite("choices","casting_ability_choice_key")
            rewrite("derived_effects","choice_key")
            rewrite("choice_defenses","choice_key") { (it["source_item_id"].referenceId() ?: 0L) in setOf(0L,owner) }
            rewrite("granted_spells","ability_choice_key") { (it["ability_choice_source"].referenceId() ?: 0L) in setOf(0L,owner) }
            if (after.text("unique_choice_key")==from) result["unique_choice_key"]=JsonPrimitive(to)
            result["choices"]=JsonArray(afterChoiceLinks(result.getValue("choices"),from,to))
        }
        "weapon_damage" -> {
            rewrite("sheet_widgets","weapon_damage_key") { it.text("value_source") == "weapon_damage" }
            rewrite("status_effects","weapon_damage_key")
            rewrite("weapon_damage","requires_damage_key")
        }
        "status_effects" -> rewrite("sheet_widgets","status_effect_key")
        "confirmed_uses" -> rewrite("roll_triggers","use_key")
        "use_resources" -> {
            for (section in listOf("feature_actions","weapon_damage","sheet_widgets","weapon_notes","confirmed_uses","weapon_uses"))
                rewrite(section,"resource_key") { (it["resource_item_id"].referenceId() ?: 0L) in setOf(0L,owner) }
            val last = after["last_charge"] as? JsonObject
            if (last?.text("resource_key")==from) result["last_charge"]=JsonObject(last+("resource_key" to JsonPrimitive(to)))
        }
    }
    return JsonObject(result)
}

private fun afterChoiceLinks(rows:JsonElement,from:String,to:String) = rows.arrayValue().map { row ->
    val filter=row.objectValue()["item_filter_from_choice"] as? JsonObject
    if (filter?.text("choice_key")==from) JsonObject(row.objectValue()+("item_filter_from_choice" to
        JsonObject(filter+("choice_key" to JsonPrimitive(to))))) else row
}
