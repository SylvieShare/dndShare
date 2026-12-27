package ru.dndshare.preview.catalogue

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

private val mainFields = mapOf(
    "armor_formula" to setOf("base","ability_ids","allow_shield"),
    "armor_bonus" to setOf("value"), "armor_minimum" to setOf("value"), "speed_bonus" to setOf("value","group"),
    "skill_proficiency" to setOf("rank","skill_ids"), "save_proficiency" to setOf("ability_ids"),
    "tool_proficiency" to setOf("rank","target_ids"), "weapon_proficiency" to setOf("target_ids"),
    "armor_proficiency" to setOf("target_ids"), "language_proficiency" to setOf("target_ids"),
    "check_bonus" to setOf("value","scopes","skill_ids"), "skill_bonus" to setOf("value","skill_ids"),
    "save_bonus" to setOf("value"), "weapon_attack_bonus" to setOf("value","weapon_kind"),
    "weapon_damage_bonus" to setOf("value","weapon_kind"), "critical_threshold" to setOf("value","weapon_kind"),
    "two_weapon_damage_modifier" to emptySet(), "two_weapon_non_light" to emptySet(),
    "roll_bonus" to setOf("formula","scopes"), "speed_multiplier" to setOf("value"),
    "ability_minimum" to setOf("value","ability_ids"), "ability_bonus" to setOf("value","ability_ids"),
    "roll_mode" to setOf("mode","scopes"), "activity_block" to setOf("scopes"),
)
private val bonuses = setOf("check_bonus","skill_bonus","save_bonus","weapon_attack_bonus","weapon_damage_bonus")
private val armor = setOf("armor_bonus","armor_minimum","speed_bonus","weapon_attack_bonus","weapon_damage_bonus","roll_mode")
private val targetTypes = mapOf("tool_proficiency" to (5L to "Инструменты"), "weapon_proficiency" to (4L to "Оружие"),
    "armor_proficiency" to (3L to "Доспехи"), "language_proficiency" to (6L to "Языки"))

private fun fieldsFor(kind:String,type:Long) = buildSet {
    addAll(mainFields[kind].orEmpty())
    if (kind in bonuses) addAll(listOf("ability_modifier","proficiency_multiplier","minimum","only_without_proficiency","ability_ids"))
    if (kind in armor) addAll(listOf("requires_armor","requires_no_armor","forbid_heavy_armor","allow_shield"))
    if (kind == "roll_mode" || kind == "roll_bonus") addAll(listOf("weapon_attacks_only","forbid_improvised","skill_ids","ability_ids"))
    if (type == 15L && "value" in this) add("value_parameter")
    if (type == 15L && kind in setOf("weapon_attack_bonus","weapon_damage_bonus")) add("target_parameter")
}
private val specific = mainFields.keys.flatMap { fieldsFor(it,15) }.toSet()

internal fun JsonObject.boundChoice(root:JsonObject) = root["choices"].arrayValue()
    .filterIsInstance<JsonObject>().firstOrNull { text("choice_key").isNotBlank() && it.text("key") == text("choice_key") }

internal fun derivedVisible(field:String,row:JsonObject,root:JsonObject,type:Long):Boolean {
    val kind = row.text("kind")
    if (field == "kind") return true
    if (kind.isEmpty()) return false
    if (kind !in mainFields) return true
    val fromChoice = row["target_from_choice"] == JsonPrimitive(true)
    return when (field) {
        "choice_values","target_from_choice" -> row.text("choice_key").isNotBlank()
        "choice_value_prefix" -> fromChoice && row.boundChoice(root)?.text("source") == "suggest_union"
        "target_ids","skill_ids" -> !fromChoice && field in fieldsFor(kind,type)
        "value" -> field in fieldsFor(kind,type) && (type != 15L || row.text("value_parameter").isBlank())
        else -> field !in specific || field in fieldsFor(kind,type)
    }
}

internal fun derivedChange(row:JsonObject, type:Long, field:String, next:MutableMap<String,JsonElement>) {
    when (field) {
        "kind" -> {
            val kind = (next[field] as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (kind.isNotBlank() && kind !in mainFields) return
            next.keys.removeAll(specific - fieldsFor(kind,type))
            next.keys.removeAll(setOf("target_ids","skill_ids"))
            if ((row.text("kind") == "activity_block") != (kind == "activity_block")) next.remove("scopes")
        }
        "choice_key" -> {
            next.keys.removeAll(setOf("choice_values","choice_value_prefix"))
            if (next[field] == null) next.remove("target_from_choice")
        }
        "target_from_choice" -> if (next[field] == JsonPrimitive(true)) next.keys.removeAll(setOf("target_ids","skill_ids"))
            else next.remove("choice_value_prefix")
        "requires_armor" -> if (next[field] == JsonPrimitive(true)) next.remove("requires_no_armor")
        "requires_no_armor" -> if (next[field] == JsonPrimitive(true)) next.remove("requires_armor")
    }
}

internal fun derivedField(field:JsonObject,row:JsonObject):JsonObject {
    val kind=row.text("kind")
    fun select(label:String,values:Map<String,String>,multiple:Boolean=true) = JsonObject(field + mapOf(
        "type" to JsonPrimitive(if (multiple) "enum_array" else "select"),"name" to JsonPrimitive(label),
        "options" to JsonArray(values.map { (id,title) -> buildJsonObject {
            if (multiple) put("value",id) else put("value",id.toInt())
            put("label",title)
        } })
    ))
    return when (field.text("key")) {
        "kind" -> JsonObject(field + ("name" to JsonPrimitive("Что изменить")))
        "rank" -> select("Владение",mapOf("1" to "Владение","2" to "Компетентность"),false)
        "target_ids" -> targetTypes[kind]?.let { (id,label) -> JsonObject(field + mapOf("type" to JsonPrimitive("suggest_array"),
            "suggest_id" to JsonPrimitive(id),"name" to JsonPrimitive(label))) } ?: field
        "scopes" -> if (kind == "activity_block") select("Что запретить",mapOf("spellcasting" to "Сотворение заклинаний","concentration" to "Концентрация"))
            else select("Какие броски",mapOf("ability_check" to "Проверки характеристик","saving_throw" to "Спасброски",
                "attack" to "Атаки","initiative" to "Инициатива","skill_check" to "Проверки навыков","tool" to "Проверки инструментов"))
        else -> field
    }
}
