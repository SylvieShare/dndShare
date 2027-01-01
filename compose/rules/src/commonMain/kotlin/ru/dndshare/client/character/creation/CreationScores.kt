package ru.dndshare.client.character.creation

import kotlin.random.Random

const val pointBuyBudget = 27
private val costs = intArrayOf(0, 1, 2, 3, 4, 5, 7, 9)
private val standardArray = listOf(15, 14, 13, 12, 10, 8)

fun CreationDraft.changeScoreMethod(next: String): CreationDraft {
    require(next in setOf("array","point","roll"))
    if (method == next) return this
    return copy(method = next, assignments = emptyMap(), scores = emptyMap())
}

fun CreationDraft.quickScores(primary: List<String>): CreationDraft {
    val ordered = (primary.filter { it in creationStats } + listOf("CON","DEX","WIS","STR","INT","CHA")).distinct()
    return changeScoreMethod("array").copy(assignments = ordered.withIndex().associate { it.value to it.index })
}

fun List<Int>.keptTotal() = sum() - (minOrNull() ?: 0)

fun CreationDraft.rollScores(random: Random = Random.Default): CreationDraft {
    val series = List(6) { List(4) { random.nextInt(1,7) } }.sortedByDescending { it.keptTotal() }
    return changeScoreMethod("roll").copy(rolls = series, priorTotals = emptyList(), assignments = emptyMap())
}

fun CreationDraft.scorePool() = when (method) {
    "array" -> standardArray
    "roll" -> when {
        rolls.isEmpty() && priorTotals.size == 6 && priorTotals.all { it in 3..18 } -> priorTotals
        rolls.size == 6 && rolls.all { row -> row.size == 4 && row.all { it in 1..6 } } ->
            rolls.map { it.keptTotal() }
        else -> emptyList()
    }
    else -> emptyList()
}

fun CreationDraft.assignScore(stat: String, index: Int?): CreationDraft {
    require(stat in creationStats)
    if (index == null) return copy(assignments = assignments - stat)
    require(index in scorePool().indices)
    val old = assignments[stat]
    val occupied = assignments.entries.find { it.value == index }?.key
    val next = assignments.toMutableMap()
    if (occupied != null) {
        if (old == null) return this
        next[occupied] = old
    }
    next[stat] = index
    return copy(assignments = next)
}

fun creationScores(draft: CreationDraft): Map<String, Int> =
    when (draft.method) {
        "point" -> creationStats.associateWith { draft.scores[it] ?: 8 }
        else -> {
            val pool = draft.scorePool()
            creationStats
                .mapNotNull { stat ->
                    draft.assignments[stat]?.let { pool.getOrNull(it) }?.let { stat to it }
                }
                .toMap()
        }
    }

private fun pointCost(value: Int) = costs.getOrNull(value - 8)

fun pointBuyRemaining(draft: CreationDraft): Int =
    pointBuyBudget - creationStats.sumOf { pointCost(draft.scores[it] ?: 8) ?: (pointBuyBudget + 1) }

fun nextScoreCost(value: Int): Int? {
    val cost = pointCost(value) ?: return null
    return pointCost(value + 1)?.minus(cost)
}

fun CreationDraft.buyScore(stat: String, value: Int): CreationDraft {
    require(method == "point" && stat in creationStats && value in 8..15)
    val next = copy(scores = scores + (stat to value))
    return if (value == 8 || value <= (scores[stat] ?: 8) || pointBuyRemaining(next) >= 0) next else this
}

enum class BackgroundPattern(val bonuses: List<Int>) {
    Split(listOf(2, 1)), Even(listOf(1, 1, 1));

    fun accepts(values: Map<String, Int>, allowed: Set<String>): Boolean {
        if (values.any { (key, bonus) -> bonus != 0 && (key !in allowed || bonus !in bonuses) }) return false
        return bonuses.all { bonus -> values.values.count { it == bonus } <= bonuses.count { it == bonus } }
    }

    fun toggle(values: Map<String, Int>, stat: String, bonus: Int, allowed: Set<String>): Map<String, Int> {
        if (values[stat] == bonus) return values - stat
        if ((values[stat] ?: 0) != 0 || bonus !in bonuses) return values
        val next = values + (stat to bonus)
        return if (accepts(next, allowed)) next else values
    }
}

fun CreationContext.backgroundBonusError(): String? {
    if (draft.version != "2024") return null
    val allowed = backgroundAbilityOptions()
    val values = draft.backgroundAsi
    if (values.any { (key, bonus) -> bonus !in 0..2 || (bonus > 0 && key !in allowed) })
        return "Бонус можно назначить только характеристикам предыстории."
    if (BackgroundPattern.entries.none { it.accepts(values, allowed) && values.values.sum() == it.bonuses.sum() })
        return "Распределите прибавки предыстории: +2/+1 или +1/+1/+1."
    return null
}
