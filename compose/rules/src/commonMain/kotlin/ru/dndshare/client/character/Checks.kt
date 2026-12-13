package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.text

private val names = listOf(
    "Атлетика", "Акробатика", "Ловкость рук", "Скрытность", "Анализ", "История", "Магия", "Природа",
    "Религия", "Внимательность", "Выживание", "Медицина", "Проницательность", "Уход за животными",
    "Выступление", "Запугивание", "Обман", "Убеждение",
)

private fun JsonObject.mode(key: String) = text(key).takeIf { it in setOf("normal", "advantage", "disadvantage") } ?: "auto"

data class Checks(val ability: SheetRollRequest, val save: SheetRollRequest, val skills: List<SheetRollRequest>)

fun DndDerivedValues.checks(id: String): Checks {
    val index = creationStats.indexOf(id)
    require(index >= 0)
    val stat = sheet.values[id].objectValue()
    val key = index + 1L
    val modifier = abilityModifier(score(id))
    val base = RuleContext(kind = "ability_check", ability = key)
    val saving = base.copy(kind = "saving_throw")
    val trained = stat["save_up"] == JsonPrimitive(true) || rank("save_proficiency", saving) > 0
    val proficiency = if (trained) sheet.proficiency() else 0
    val title = statTitles[index]
    val skills = stat["skills"].objectValue()
    val rows = ((1L..18L).filter { skillStat(it) == id }.map { it.toString() } + skills.keys).distinct().map { code ->
        val data = skills[code].objectValue()
        val number = code.toLongOrNull()
        val context = base.copy(kind = "skill_check", skill = number)
        val rank = maxOf(data["up"].number(), rank("skill_proficiency", context))
        val label = data.text("override_title").ifBlank {
            metadata.suggests["15"]?.firstOrNull { it.id == number }?.value
                ?: names.getOrNull((code.toIntOrNull() ?: 0) - 1) ?: "Навык $code"
        }
        SheetRollRequest(label, "skill_check", key, skill = number, proficiencyRank = rank,
            manualMode = data.mode("roll_mode"), bonus = modifier + rank * sheet.proficiency() +
                data["bonuses"].bonusTotal() + bonus("skill_bonus", context.copy(proficient = rank > 0)))
    }
    return Checks(
        SheetRollRequest(title, "ability_check", key, bonus = modifier + bonus("check_bonus", base),
            manualMode = stat.mode("check_roll_mode")),
        SheetRollRequest("Спасбросок · $title", "saving_throw", key,
            bonus = modifier + proficiency + stat["save_bonuses"].bonusTotal() + bonus("save_bonus", saving),
            manualMode = stat.mode("save_roll_mode"), proficiencyRank = if (trained) 1 else 0),
        rows,
    )
}
