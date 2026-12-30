package ru.dndshare.client.red

import kotlinx.serialization.json.JsonObject
import ru.dndshare.client.model.text

/** Describe only effects known before resolution. The server decides the exact cost and outcome. */
enum class RedRollImpact(val key: String, val title: String, val warning: String? = null) {
    Check("check", "Проверка навыка"),
    Initiative("initiative", "Инициатива"),
    Attack("attack", "Атака", "Если оружие использует боеприпасы, атака потратит их даже при промахе."),
    Damage("damage", "Урон", "Урон последней атаки можно бросить только один раз."),
    Death("death", "Проверка смерти", "При провале персонаж погибнет. При успехе следующая проверка смерти станет сложнее."),
    Injury("injury", "Травма", "Бросок 2d6 добавит новую травму. Урон и удача не списываются. Повторяющиеся травмы перебрасываются."),
    Role("role", "Проверка роли"),
    Interface("interface", "Интерфейс", "Действие может потратить сетевые действия или изменить состояние программы."),
    Medicine("medicine", "Медицина"),
    Manufacture("manufacture-medicine", "Изготовление препарата", "Изготовление займёт час. Материалы стоят 200 €$ при любом исходе."),
    Threat("net-threat", "Атака ЛЬДА", "ЛЁД использует атаку этого хода. Персонаж или программа могут получить урон."),
}

fun JsonObject.redRollImpact(): RedRollImpact? {
    val kind = text("kind")
    return RedRollImpact.entries.firstOrNull { it.key == kind }
}

fun JsonObject.redRollWarning(): String? {
    val impact = redRollImpact()
    if (impact == RedRollImpact.Interface && text("mode") in setOf("scanner", "speed")) return null
    return impact?.warning
}
