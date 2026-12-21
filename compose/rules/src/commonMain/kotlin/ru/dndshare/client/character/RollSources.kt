package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

data class RollSource(
    val label: String,
    val mechanic: String,
    val item: CatalogueItem? = null,
    val mode: String = "",
    val bonusKey: String? = null,
    val formula: String = "",
)

private fun modeTitle(mode: String) = if (mode == "advantage") "Преимущество" else "Помеха"

private fun DndDerivedValues.stealthId(): Long {
    // Character-specific labels never change the underlying skill.
    return metadata.suggests["15"]?.firstOrNull {
        it.userId == null && it.value.trim().let { name ->
            name.equals("Скрытность", ignoreCase = true) || name.equals("Stealth", ignoreCase = true)
        }
    }?.id ?: DEFAULT_STEALTH_SKILL_ID
}

internal fun DndDerivedValues.modeSources(request: SheetRollRequest): List<RollSource> = buildList {
    val tool = items[request.sourceItemId]?.typeId == 14L && request.kind == "ability_check"
    val context = if (tool) request.ruleContext().copy(kind = "tool", target = null) else request.ruleContext()
    for (source in rules("roll_mode", context)) {
        val mode = source.rule.text("mode")
        if (mode in listOf("advantage", "disadvantage"))
            add(RollSource(source.sourceLabel.ifBlank { "Эффект" }, modeTitle(mode), source.sourceItem, mode))
    }
    val body = gear.worn(false)
    if (request.kind == "skill_check" && request.skill == stealthId() &&
        body?.data?.get("stealth_disadvantage") == JsonPrimitive(true)) {
        add(RollSource("Доспех: помеха Скрытности", "Помеха к проверке Скрытности", body, "disadvantage"))
    }
    if (request.ability == 1L || request.ability == 2L) {
        for (armor in listOfNotNull(body, gear.worn(true).takeIf { sheet.sourceVersion != "2024" })) {
            if (!armorProficient(armor, this@modeSources))
                add(RollSource("Нет владения доспехом", "Помеха из-за отсутствия владения", armor, "disadvantage"))
        }
    }
    val level = sheet.values["exhaustion"].objectValue()["level"].number()
    if (sheet.sourceVersion != "2024" &&
        (level >= 1 && request.kind in setOf("ability_check", "skill_check", "initiative") ||
            level >= 3 && request.kind in setOf("saving_throw", "attack"))) {
        add(RollSource("Истощение", "Помеха · уровень $level", mode = "disadvantage"))
    }
}

fun DndDerivedValues.rollMode(request: SheetRollRequest): String =
    automaticRollMode(request.manualMode, modeSources(request).map { it.mode })

internal fun DndDerivedValues.diceBonuses(request: SheetRollRequest): List<OwnedDerivedRule> {
    val scope = if (request.kind == "skill_check") "ability_check" else request.kind
    return rules("roll_bonus", request.ruleContext().copy(kind = scope)).filter {
        it.rule.text("formula").isNotBlank()
    }
}

fun DndDerivedValues.statSources(request: SheetRollRequest, id: String, skillKey: String?): List<RollSource> = buildList {
    addAll(modeSources(request))
    val context = request.ruleContext()
    val kind = when (request.kind) {
        "saving_throw" -> "save"
        "skill_check" -> "skill"
        else -> "check"
    }
    val target = when (kind) {
        "save" -> "к спасброску"
        "skill" -> "к навыку"
        else -> "к проверке"
    }
    for (source in effects) {
        val rule = source.rule
        if (!source.status || rule["ability_ids"].arrayValue().none { it.referenceId() == request.ability }) continue
        val value = rule["value"].number()
        val detail = when (rule.text("kind")) {
            "ability_bonus" -> signed(value) + " к характеристике"
            "ability_minimum" -> "Характеристика не ниже $value"
            else -> continue
        }
        add(RollSource(source.sourceLabel, detail, source.sourceItem))
    }
    for (source in rules(kind + "_bonus", context)) {
        val amount = numericValue(source.rule)
        if (amount != 0) add(RollSource(source.sourceLabel, signed(amount) + " $target", source.sourceItem))
    }
    for (source in rules(kind + "_proficiency", context.copy(proficient = false))) {
        val rank = source.rule["rank"].number(1)
        if (rank > 0 && rank == request.proficiencyRank)
            add(RollSource(source.sourceLabel, if (rank >= 2) "Экспертиза" else "Владение", source.sourceItem))
    }
    val stat = sheet.values[id].objectValue()
    for (raw in stat["value"].objectValue()["bonuses"].arrayValue()) {
        val row = raw.bonusRow()
        val amount = row["value"].number()
        if (amount == 0) continue
        val feat = row.text("sourceFeatKey").removePrefix("feat:")
        val entry = if (feat.isBlank()) null else sheet.values["abilities_feats"].arrayValue()
            .map { it.objectValue() }.firstOrNull { it.text("uid").ifBlank { it.text("id") } == feat }
        val item = items[entry?.get("id").referenceId()]
        val name = row.text("name").ifBlank { row.text("title").ifBlank { "Вручную" } }
        add(RollSource(name, signed(amount) + " к характеристике", item))
    }
    val manual = when (kind) {
        "skill" -> stat["skills"].objectValue()[skillKey].objectValue()["bonuses"]
        "save" -> stat["save_bonuses"]
        else -> null
    }
    for (raw in manual.arrayValue()) {
        val row = raw.bonusRow()
        val amount = row["value"].number()
        if (amount != 0) add(RollSource(row.text("name").ifBlank { row.text("title").ifBlank { "Вручную" } },
            signed(amount) + " $target"))
    }
    val level = sheet.values["exhaustion"].objectValue()["level"].number()
    if (sheet.sourceVersion == "2024" && level > 0) add(RollSource("Истощение", "−${level * 2} к броску"))
    for (source in diceBonuses(request)) {
        add(RollSource(source.sourceLabel, "+ " + source.rule.text("formula") + " к броску",
            source.sourceItem, bonusKey = source.rule.text("key"), formula = source.rule.text("formula")))
    }
}
