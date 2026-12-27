package ru.dndshare.preview.catalogue

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

private val termPattern = Regex("[0-9]*d[0-9]+|[0-9]+")
internal fun validCatalogueFormula(value: String): Boolean {
    val clean = value.lowercase().replace('к','d').replace('д','d').filterNot(Char::isWhitespace)
    return clean.length in 1..100 && clean.split('+').all(termPattern::matches)
}

private fun JsonObject.positive(key: String) = (text(key).toDoubleOrNull() ?: 0.0) > 0
private fun JsonObject.flag(key: String) = text(key) in setOf("true","1")
private fun JsonObject.inverted(low: String,high: String): Boolean {
    val a = text(low).toDoubleOrNull() ?: return false
    val b = text(high).toDoubleOrNull() ?: return false
    return a > b
}

internal fun catalogueProfileIssue(type: Long, data: JsonObject): String? {
    if (type==19L) weaponPropertyIssue(data)?.let { return it }
    stockIssue(data)?.let { return it }
    choiceIssue(data)?.let { return it }
    combatIssue(data)?.let { return it }
    for ((i,action) in data.objectRows("feature_actions").withIndex()) {
        actionIssue(action,data)?.let { return "Действие №" + (i+1) + " · " + it }
    }
    if (data.text("level_source") == "class" && (data["level_class_id"].referenceId() ?: 0L) <= 0)
        return "Выберите класс для расчётов способности."
    for ((i,rule) in data.objectRows("derived_effects").withIndex()) {
        val label = "Изменение показателя №" + (i+1) + " · "
        if (rule.text("kind").isBlank()) return label + "выберите показатель."
        if ((rule.flag("target_from_choice") || rule["choice_values"].arrayValue().isNotEmpty()) && rule.text("choice_key").isBlank())
            return label + "выберите связанный выбор игрока."
        if (rule.flag("requires_armor") && rule.flag("requires_no_armor")) return label + "проверьте условия ношения доспеха."
    }
    val damageKeys = data.objectRows("weapon_damage").map { it.text("key") }.toSet()
    for ((i,link) in data.objectRows("status_effects").withIndex()) {
        val label = "Эффект №" + (i+1) + " · "
        if ((link["effect"].referenceId() ?: 0) <= 0) return label + "выберите эффект."
        if (link.text("weapon_damage_key").isNotBlank() && link.text("weapon_damage_key") !in damageKeys)
            return label + "выберите существующий дополнительный урон."
        val duration = link["duration"].objectValue()
        if (duration.text("kind") in setOf("rounds","minutes","hours","days") &&
            duration.text("formula").isBlank() && !duration.positive("value")) return label + "укажите длительность."
        for (binding in link.objectRows("parameter_bindings")) {
            if (binding.text("source") == "scaling_value" && data.objectRows("scaling").isEmpty())
                return label + "добавьте прогрессию для расчёта параметра."
            if (binding.inverted("minimum","maximum")) return label + "минимум параметра выше максимума."
            if (binding["step"] != null && !binding.positive("step")) return label + "шаг должен быть больше нуля."
        }
    }
    if (type == 5L) spellIssue(data)?.let { return it }
    if (type == 19L) when (data.text("type")) {
        "оружие" -> if (data["weapon"] !is JsonObject) return "Выберите оружейную основу."
        "броня","щит" -> if (data["armor_base"] !is JsonObject) return "Выберите основу доспеха или щита."
    }
    if (data["treasure"].objectValue().inverted("min_level","max_level"))
        return "Сокровища · минимальный уровень выше максимального."
    val cost = data["cost"].objectValue()
    if (data.flag("available_in_starting_shop") && ("min" in cost || "max" in cost) && cost.text("value").isBlank())
        return "Для продажи при создании персонажа укажите точную цену."
    for ((i,note) in data.objectRows("weapon_notes").withIndex()) {
        if (note.text("title").isBlank() || note.text("description").replace(Regex("<[^>]*>"),"").isBlank() ||
            note.text("kind") !in setOf("rule","curse") || note.text("when") !in setOf("active","attuned","always"))
            return "Памятка №" + (i+1) + " · заполните название, описание, тип и условие показа."
    }
    if ((type == 1L && data.inverted("range_min","range_max")) || data["weapon"].objectValue().inverted("range_min","range_max"))
        return "Предельная дистанция не может быть меньше обычной."
    val duration = data["duration"].objectValue()
    if (type == 15L && duration.text("kind") in setOf("rounds","minutes","hours") && !duration.positive("value"))
        return "Укажите длительность эффекта больше нуля."
    return null
}

private fun spellIssue(data: JsonObject): String? {
    val damage = data["damage"].objectValue()
    for (rule in listOf(damage) + data.objectRows("rolls").filter { it.text("kind") == "damage" }) {
        val parts = rule.objectRows("dices") + rule.objectRows("addon")
        if (rule["type_choices"].arrayValue().isNotEmpty() && parts.isNotEmpty() &&
            parts.all { it.text("type") !in setOf("","0") || it["type"] is JsonObject })
            return "Оставьте тип урона пустым хотя бы у одной составляющей формулы для выбора при броске."
    }
    val table = damage["roll_table"] as? JsonObject
    val count = table?.text("count")?.toIntOrNull() ?: 0
    if (table != null) {
        if (damage["type_choices"].arrayValue().isNotEmpty())
            return "Выберите один способ определения типа урона — свободный выбор или таблицу."
        val sides = table.text("sides").toIntOrNull() ?: 0
        val rows = table.objectRows("rows")
        if (sides !in 2..100 || count !in 1..10 || rows.size != sides ||
            rows.map { it.text("value").toIntOrNull() }.toSet() != (1..sides).toSet() ||
            rows.any { it.text("damage_type") in setOf("","0") && it["damage_type"] !is JsonObject })
            return "Проверьте число костей и укажите тип урона для каждой грани без повторов."
    }
    if (damage["attack_chain"].objectValue().text("trigger") == "matching_damage" &&
        (table == null || table.text("source") == "separate" || count < 2))
        return "Для совпадения нужны хотя бы две кости из броска урона."
    val creation = data.objectRows("item_creation")
    if (creation.isNotEmpty() && data.flag("concentration"))
        return "Создание переносимых предметов с концентрацией не поддерживается."
    if (creation.any { it.flag("choose_count") && it.objectRows("outputs").size != 1 })
        return "Для выбора количества оставьте один вид создаваемых предметов."
    val time = data["time"].objectValue()
    if (time.text("kind") in setOf("rounds","minutes","hours","days") && (time.text("value").toIntOrNull() ?: 0) <= 0)
        return "Укажите положительное целое время."
    if (time.text("kind") == "custom" && time.text("text").isBlank()) return "Укажите своё время применения."
    val range = data["range"].objectValue()
    val kind = range.text("kind")
    if (kind == "ranged" && !range.positive("distance")) return "Укажите дальность больше нуля."
    if (kind != "custom" && range.text("shape").isNotBlank() && !range.positive("size")) return "Укажите размер области."
    if (kind == "custom" && range.text("text").isBlank()) return "Укажите свою дистанцию."
    return null
}
