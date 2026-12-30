package ru.dndshare.client.character

import kotlin.random.Random
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

private val manualRollModes = setOf("normal", "advantage", "disadvantage")

data class ResolvedRollMode(val mode: String, val cancelled: Boolean = false)

fun resolveRollMode(manual: String, effects: List<String>): ResolvedRollMode {
    if (manual in manualRollModes) return ResolvedRollMode(manual)
    val advantage = "advantage" in effects
    val disadvantage = "disadvantage" in effects
    return when {
        advantage && disadvantage -> ResolvedRollMode("normal", cancelled = true)
        advantage -> ResolvedRollMode("advantage")
        disadvantage -> ResolvedRollMode("disadvantage")
        else -> ResolvedRollMode("normal")
    }
}

fun automaticRollMode(manual: String, effects: List<String>): String = resolveRollMode(manual, effects).mode

fun rollEffects(derived: DndDerivedValues, request: SheetRollRequest): Pair<List<String>, List<String>> {
    val sources = derived.modeSources(request)
    return sources.map { it.mode } to sources.map { it.label }.distinct()
}

fun rollSheet(
    request: SheetRollRequest,
    derived: DndDerivedValues,
    selectedMode: String = request.manualMode,
    natural: List<Int>? = null,
    random: Random = Random.Default,
): SheetRollResult {
    if (request.formula != null) return rollSheetFormula(request,random)
    val mode = automaticRollMode(selectedMode, rollEffects(derived, request).first)
    val rolls = natural ?: List(if (mode == "normal") 1 else 2) { random.nextInt(1, 21) }
    return resolvePreparedD20(prepareD20Roll(request, derived, selectedMode, random), rolls)
}

/** Formula dice use no d20 modes, character modifiers or system-specific state. */
fun rollSheetFormula(request: SheetRollRequest, random: Random = Random.Default): SheetRollResult {
    val formula = requireNotNull(request.formula)
    val result =
        if (request.damageTerms.isEmpty()) rollDice(formula, random)
        else rollDamageTerms(request.damageTerms, random)
    val minimum = request.minimumTotal
    val adjusted = minimum != null && result.total < minimum
    val total = if (adjusted) requireNotNull(minimum) else result.total
    val adjustments =
        if (adjusted)
            listOf(
                buildJsonObject {
                    put("label", "Минимальный урон")
                    put("original", result.total)
                    put("value", total)
                }
            )
        else emptyList()
    return SheetRollResult(
        request.title,
        "normal",
        result.dice,
        null,
        0,
        total = total,
        parts = result.parts,
        byType =
            if (adjusted)
                listOf(
                    buildJsonObject {
                        put("label", JsonNull)
                        put("color", JsonNull)
                        put("value", total)
                    }
                )
            else result.byType,
        expression = formula,
        adjustments = adjustments,
    )
}

private fun rollDamageTerms(terms: List<SheetDamageTerm>, random: Random): DiceResult {
    val results = terms.map { term ->
        val rolled = rollDice(term.expression, random)
        rolled.copy(
            parts =
                rolled.parts.map {
                    JsonObject(
                        it +
                            mapOf(
                                "label" to
                                    (term.label.takeIf(String::isNotBlank)?.let(::JsonPrimitive)
                                        ?: JsonNull),
                                "color" to
                                    (term.color.takeIf(String::isNotBlank)?.let(::JsonPrimitive)
                                        ?: JsonNull),
                            )
                    )
                }
        )
    }
    val dice = results.flatMap { it.dice }
    require(dice.size <= 2000) { "В одном броске допускается до 2000 костей." }
    val parts = results.flatMap { it.parts }
    val total = results.sumOf { it.total }
    val grouped = results.zip(terms).groupBy { it.second.label }
    val types = grouped.map { (label, rows) ->
        buildJsonObject {
            put("label", label.takeIf(String::isNotBlank)?.let(::JsonPrimitive) ?: JsonNull)
            put(
                "color",
                rows.first().second.color.takeIf(String::isNotBlank)?.let(::JsonPrimitive)
                    ?: JsonNull,
            )
            put("value", rows.sumOf { it.first.total })
        }
    }
    return DiceResult(terms.joinToString("+") { it.expression }, dice, total, parts, types)
}
