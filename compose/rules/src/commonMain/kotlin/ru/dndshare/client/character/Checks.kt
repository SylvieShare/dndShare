package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.text

internal const val DEFAULT_STEALTH_SKILL_ID = 3L

// Fallbacks follow the base D&D skill catalogue, including offline sheets.
private val names = listOf(
    "Атлетика", "Акробатика", "Скрытность", "Ловкость рук", "Магия", "История", "Природа",
    "Религия", "Расследование", "Внимание", "Медицина", "Выживание", "Дрессировка",
    "Проницательность", "Обман", "Убеждение", "Исполнение", "Запугивание",
)

fun DndDerivedValues.baseSkillTitle(code: String): String? =
    metadata.suggests["15"]?.firstOrNull { it.id == code.toLongOrNull() }?.value
        ?: names.getOrNull((code.toIntOrNull() ?: 0) - 1)

private fun JsonObject.mode(key: String) = text(key).takeIf { it in setOf("normal", "advantage", "disadvantage") } ?: "auto"

data class Checks(val ability: SheetRollRequest, val save: SheetRollRequest, val skills: List<SheetRollRequest>, val skillKeys:List<String>)

fun DndDerivedValues.checks(id: String): Checks {
    val index = creationStats.indexOf(id)
    require(index >= 0)
    val stat = sheet.values[id].objectValue()
    val key = index + 1L
    val calculated=metrics.stats.getValue(id)
    val title = statTitles[index]
    val skills = stat["skills"].objectValue()
    val keys=statSkills(id,stat)
    val rows = keys.map { code ->
        val data=skills[code].objectValue()
        val number=code.toLongOrNull()
        val rating=calculated.skills.getValue(code)
        val label = data.text("override_title").ifBlank {
            baseSkillTitle(code) ?: "Навык $code"
        }
        SheetRollRequest(label, "skill_check", key, skill = number, proficiencyRank = rating.rank,
            manualMode = data.mode("roll_mode"), bonus = rating.total)
    }
    return Checks(
        SheetRollRequest(title, "ability_check", key, bonus = calculated.check,
            manualMode = stat.mode("check_roll_mode")),
        SheetRollRequest("Спасбросок · $title", "saving_throw", key,
            bonus = calculated.save.total,
            manualMode = stat.mode("save_roll_mode"), proficiencyRank = calculated.save.rank),
        rows,keys,
    )
}

/** The header, skill menu and printout all read the same resolved Go score. */
data class PassiveCheck(val skill:Long,val label:String,val score:CheckValue) {
    val adjustment get()=score.passive-10-score.total
    val formula get()="10 "+signed(score.total)+when(adjustment) {
        5 -> " + 5 (преимущество)"
        -5 -> " − 5 (помеха)"
        else -> ""
    }
}

fun DndDerivedValues.passiveChecks():List<PassiveCheck> =
    listOf(10L to "WIS",9L to "INT").mapNotNull { (skill,stat) ->
        val key=skill.toString()
        val score=metrics.stats[stat]?.skills?.get(key) ?: return@mapNotNull null
        val label=sheet.values[stat].objectValue()["skills"].objectValue()[key].objectValue()
            .text("override_title").ifBlank { baseSkillTitle(key).orEmpty() }
        PassiveCheck(skill,label,score)
    }
