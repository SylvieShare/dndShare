package ru.dndshare.preview.catalogue

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

internal fun JsonObject.combatRows(key:String) = this[key].arrayValue().filterIsInstance<JsonObject>()
internal fun JsonObject.scaledDamage() = this["dice_count_level_divisor"]?.let { it != JsonNull } == true
internal fun JsonObject.spendsDamage() = text("uses_resource") in setOf("true","1") || text("resource_key").isNotBlank()

internal fun damageMode(row:JsonObject,scaled:Boolean):JsonObject = if (scaled)
    JsonObject((row - "dice_count") + mapOf("dice_count_level_divisor" to JsonPrimitive(2),"dice_count_rounding" to JsonPrimitive("up")))
else JsonObject((row - setOf("dice_count_level_divisor","dice_count_rounding")) + ("dice_count" to JsonPrimitive(1)))

internal fun damageSteps(rule:JsonObject):List<Pair<Int,Int>> = buildList {
    val first = rule["level"].number(1).coerceAtLeast(1)
    for (level in first..20) {
        val n = weaponDamageDiceCount(rule,level)
        if (n > 0 && lastOrNull()?.second != n) add(level to n)
    }
}

internal fun combatVisible(path:String,row:JsonObject):Boolean = when(path) {
    "roll_triggers.action" -> row.text("action")!="reroll"
    "weapon_damage.dice_count" -> !row.scaledDamage()
    "weapon_damage.dice_count_level_divisor","weapon_damage.dice_count_rounding" -> row.scaledDamage()
    "weapon_damage.resource_key","weapon_damage.resource_cost","weapon_damage.resource_units_max" -> row.spendsDamage()
    "sheet_widgets.status_effect_key","sheet_widgets.active_label","sheet_widgets.inactive_label" -> row.text("kind") == "toggle"
    "sheet_widgets.value_source","sheet_widgets.resource_key" -> row.text("kind") != "note"
    "sheet_widgets.value" -> row.text("kind") != "note" && row.text("value_source").isBlank()
    "sheet_widgets.weapon_damage_key" -> row.text("kind") != "note" && row.text("value_source") == "weapon_damage"
    else -> true
}

internal fun combatChange(path:String, text:String, next:MutableMap<String,JsonElement>) {
    when (path) {
        "weapon_damage.uses_resource" -> if (text=="true") next["resource_cost"]=JsonPrimitive(1)
            else next.keys.removeAll(setOf("uses_resource","resource_key","resource_cost","resource_units_max"))
        "sheet_widgets.kind" -> {
            if (text!="toggle") next.keys.removeAll(setOf("status_effect_key","active_label","inactive_label"))
            if (text=="note") next.keys.removeAll(setOf("value","value_source","weapon_damage_key","resource_key","key"))
        }
        "sheet_widgets.value_source" -> {
            if (text.isNotBlank()) next.remove("value")
            if (text!="weapon_damage") next.remove("weapon_damage_key")
        }
    }
}

internal fun combatIssue(data:JsonObject):String? {
    val damage = data.combatRows("weapon_damage")
    val rules = damage.associateBy { it.text("key") }
    val resources = data.combatRows("use_resources").map { it.text("key") }.toSet()
    if (rules.size != damage.size) return "Дополнительный урон · ключи должны различаться."
    for ((i,rule) in damage.withIndex()) {
        val label = "Дополнительный урон №" + (i+1) + " · "
        val key = rule.text("key")
        if (key.isBlank()) return label + "задайте ключ."
        if (rule.text("dice").isBlank()) return label + "выберите кость."
        val count = if (rule.scaledDamage()) "dice_count_level_divisor" else "dice_count"
        if ((rule.text(count).toIntOrNull() ?: 0) < 1) return label + "укажите целое положительное количество или шаг."
        val seen = mutableSetOf(key)
        var parent = rule.text("requires_damage_key")
        while (parent.isNotBlank()) {
            if (!seen.add(parent)) return label + "обнаружена циклическая зависимость."
            parent = rules[parent]?.text("requires_damage_key") ?: return label + "связанное правило не найдено."
        }
        if (rule.spendsDamage()) {
            val resource = rule.text("resource_key")
            if (if (resource.isEmpty()) !data.hasMainResource() else resource !in resources)
                return label + "выберите доступный ресурс."
            if (rule["resource_cost"] != null && (rule.text("resource_cost").toIntOrNull() ?: 0) < 1)
                return label + "стоимость должна быть целым числом от 1."
        }
        if (rule["resource_units_max"]?.let { it != JsonNull } == true &&
            (!rule.spendsDamage() || (rule.text("resource_units_max").toIntOrNull() ?: 0) !in 2..20))
            return label + "включите расход и задайте от 2 до 20 ячеек."
    }
    for ((i,panel) in data.combatRows("sheet_widgets").withIndex()) {
        val label = "Панель №" + (i+1) + " · "
        if (panel.text("kind")=="note") {
            if (panel.text("key").isBlank()) return label + "выберите панель для дополнения."
            continue
        }
        if (panel.text("kind")=="toggle" && data.combatRows("status_effects").none {
                it.text("target")!="other" && it.text("key").isNotBlank() && it.text("key")==panel.text("status_effect_key")
            }) return label + "выберите связанный эффект для персонажа."
        if (panel.text("value_source")=="weapon_damage" && panel.text("weapon_damage_key") !in rules)
            return label + "выберите существующее правило урона."
        if (panel.text("value_source")=="scaling" && data.combatRows("scaling").isEmpty())
            return label + "добавьте таблицу развития с уровнем."
        if (panel.text("resource_key").isNotBlank() && panel.text("resource_key") !in resources)
            return label + "выберите доступный ресурс."
    }
    for (row in data.combatRows("defenses")) {
        if (row.text("kind").isBlank() || (row["damage_type"].referenceId() ?: 0L) <= 0L)
            return "Защита · выберите вид защиты и тип урона."
    }
    for (trigger in data.combatRows("roll_triggers")) {
        val key = trigger.text("use_key")
        if (key.isNotBlank() && data.combatRows("confirmed_uses").none { it.text("key")==key })
            return "Переброс · выберите существующее применение предмета."
    }
    return null
}
