package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.text

val weaponDamageSides = listOf(4,6,8,10,12,20,100)

private fun invalidDice(row:JsonObject):Boolean {
    val die=row.text("dice")
    return weaponDamageSides.none { die=="d$it" } || row["dice_count"].number() !in 1..100 ||
        (row["damage_type"].referenceId() ?: 0L)<=0L
}

fun weaponUseIssue(rule:JsonObject):String? {
    if (rule.text("key").isBlank() || rule.text("title").isBlank()) return "Укажите название и ключ применения."
    val mode=rule.text("attack_mode")
    if (mode !in setOf("thrown","melee","ranged")) return "Выберите способ атаки."
    val distance=rule["range_ft"].number()
    if (mode!="melee" && distance !in 1..10000) return "Дистанция атаки должна быть от 1 до 10 000 футов."
    if (rule["resource_cost"].number(-1) !in 0..100) return "Укажите расход от 0 до 100."
    val steps=rule["steps"].arrayValue()
    if (steps.isEmpty()) return "Добавьте хотя бы один шаг после атаки."
    val keys=mutableSetOf<String>()
    for ((index,raw) in steps.withIndex()) {
        val step=raw.objectValue()
        val prefix="Шаг " + (index+1) + " · "
        val key=step.text("key")
        if (key.isBlank() || !keys.add(key) || step.text("title").isBlank()) return prefix+"нужны название и уникальный ключ."
        val kind=step.text("kind")
        if (kind !in setOf("damage","weapon_damage")) return prefix+"выберите вид урона."
        if (invalidDice(step)) return prefix+"укажите кость, количество от 1 до 100 и тип урона."
        val save=step["save"]
        if (save!=null && save!=JsonNull && (kind!="damage" || save !is JsonObject ||
                save["ability"].number() !in 1..6 || save["dc"].number() !in 1..99))
            return prefix+"для отдельного урона выберите характеристику и СЛ от 1 до 99."
        val area=step["area"]
        if (area!=null && area!=JsonNull) {
            if (distance !in 1..10000) return prefix+"задайте длину линии в дистанции применения."
            if (kind!="damage" || area !is JsonObject || area.text("shape")!="line" || area["width_ft"].number() !in 1..1000)
                return prefix+"ширина линии должна быть от 1 до 1 000 футов."
        }
    }
    return null
}

fun selectedTargetIssue(rule:JsonObject):String? {
    if (rule.text("title").isBlank()) return "Укажите название выбранной цели."
    if (rule["duration_dawns"].number() !in 1..100 || rule["cooldown_dawns"].number(-1) !in 0..100)
        return "Укажите срок от 1 до 100 рассветов и ожидание от 0 до 100."
    val damage=rule["damage"]
    if (damage!=null && damage!=JsonNull && (damage !is JsonObject || invalidDice(damage)))
        return "Для урона по цели нужны кость, количество от 1 до 100 и тип урона."
    return null
}
