package ru.dndshare.client.character

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

@Serializable
data class SpellRollOptions(
    val kind: String = "attack",
    val optionKey: String = "damage",
    val castLevel: Int = 0,
    val critical: Boolean = false,
    val damageType: Long? = null,
    val mode: String = "auto",
    val excludedBonuses: List<String> = emptyList(),
    val typeChoices: Map<String, Long> = emptyMap(),
)

data class SpellReadout(
    val item: CatalogueItem,
    val reference: JsonObject,
    val tab: JsonObject?,
    val ability: Long?,
    val modifier: Int,
    val attack: Int,
    val save: Int,
    val characterLevel: Int,
    val spellModifiers: SpellModifiers,
    val calculatedSave:Int=save,
)

fun spellReadout(
    sheet: CharacterSheet,
    key: String,
    items: Map<Long, CatalogueItem>,
    metadata: HandbookMetadata,
    casting:CastingScore,
    grants: List<JsonObject>? = null,
): SpellReadout {
    val ref = findSpellReference(sheet, key) { grants ?: sheet.availableGrants(items) } ?: error("Заклинания больше нет в книге.")
    val item = items[ref.referenceId()] ?: error("Дождитесь загрузки описания заклинания.")
    val tabs = sheet.values["spells"].objectValue()["tabs"].arrayValue().map { it.objectValue() }
    val tab =
        if (ref["source"] is JsonObject) tabs.firstOrNull { it.text("key") == ref.text("tab_key") }
        else
            tabs.firstOrNull { tab ->
                tab["spells"].arrayValue().any { it.objectValue().text("key") == key }
            }
    val ability =
        (ref["casting_ability"].referenceId()?.takeIf { it>0 } ?: tab?.get("casting_ability").referenceId())?.takeIf { it in 1..6 }
    val derived = DndDerivedValues(sheet, items, metadata)
    return SpellReadout(
        item,
        ref,
        tab,
        ability,
        casting.modifier,
        casting.attack,
        casting.save,
        sheet.values["lvl"].objectValue()["level"].number(1),
        derived.spellModifiers(item.id),
        casting.calculated,
    )
}

data class SpellScaling(
    val byCharacterLevel: Boolean,
    val levels: List<Int>,
    val slotStep: Int,
    val limit: Int?,
) {
    fun steps(base: Int, castLevel: Int, charLevel: Int): Int {
        val level = if (byCharacterLevel) charLevel else castLevel.takeIf { it > 0 } ?: base
        if (levels.isNotEmpty()) return levels.count { it <= level }
        val count = (level - base).coerceAtLeast(0) / slotStep
        return limit?.let { minOf(it, count) } ?: count
    }
}

fun spellScaling(rule: JsonObject): SpellScaling? = when (rule.text("scaling")) {
    "slot" -> SpellScaling(false, rule["scaling_levels"].arrayValue().map { it.objectValue()["level"].number() },
        rule["scaling_step"].number(1).coerceAtLeast(1),
        rule["scaling_max_steps"]?.takeUnless { it == JsonNull }?.number()?.coerceAtLeast(0))
    "cantrip" -> SpellScaling(true, listOf(5, 11, 17), 1, null)
    else -> null
}

fun spellScalingSteps(rule: JsonObject, base: Int, castLevel: Int, charLevel: Int): Int =
    spellScaling(rule)?.steps(base, castLevel, charLevel) ?: 0

fun spellInstances(rule: JsonObject, base: Int, castLevel: Int, charLevel: Int): Int =
    (rule["instances"].number(1) + rule["addon_instances"].number() * spellScalingSteps(rule, base, castLevel, charLevel))
        .coerceAtLeast(1)

data class SpellRuleOption(
    val key: String,
    val kind: String,
    val label: String,
    val rule: JsonObject,
)

fun spellRuleOptions(item: CatalogueItem): List<SpellRuleOption> = buildList {
    for (kind in listOf("damage", "heal")) {
        val rule = item.data[kind].objectValue()
        if (rule["dices"].arrayValue().isNotEmpty())
            add(SpellRuleOption(kind, kind, if (kind == "damage") "Урон" else "Лечение", rule))
    }
    for ((index, raw) in item.data["rolls"].arrayValue().withIndex()) {
        var rule = raw.objectValue()
        val kind = rule.text("kind").ifBlank { "effect" }
        if (
            kind == "damage" &&
                (rule["type_choices"] == null || rule["type_choices"] == JsonNull) &&
                item.data["damage"].objectValue()["type_choices"].arrayValue().isNotEmpty() &&
                (rule["dices"].arrayValue() + rule["addon"].arrayValue()).any {
                    it.objectValue()["type"].referenceId() == null
                }
        )
            rule =
                JsonObject(
                    rule +
                        ("type_choices" to
                            item.data["damage"].objectValue().getValue("type_choices"))
                )
        add(SpellRuleOption("effect:$index", kind, rule.text("label").ifBlank { "Эффект" }, rule))
    }
}

fun spellRollTerms(
    readout: SpellReadout,
    option: SpellRuleOption,
    options: SpellRollOptions,
    metadata: HandbookMetadata,
): List<SheetDamageTerm> {
    val rule = option.rule
    val allowed =
        rule["type_choices"]
            .arrayValue()
            .mapNotNull { it.referenceId() }
            .filter { it > 0 }
            .distinct()
    val type = options.damageType ?: allowed.singleOrNull()
    require(allowed.isEmpty() || type in allowed) { "Выберите тип урона." }
    val steps =
        spellScalingSteps(
            rule,
            readout.item.data["lvl"].number(),
            options.castLevel,
            readout.characterLevel,
        )
    val rows = rule["dices"].arrayValue().map { it.objectValue() }.toMutableList()
    if (steps > 0)
        for (raw in rule["addon"].arrayValue()) {
            val addon = raw.objectValue()
            val index = rows.indexOfFirst {
                it["dice_id"] == addon["dice_id"] &&
                    (it["type"] ?: JsonNull) == (addon["type"] ?: JsonNull)
            }
            if (index >= 0)
                rows[index] =
                    JsonObject(
                        rows[index] +
                            mapOf(
                                "count" to
                                    JsonPrimitive(
                                        rows[index]["count"].number() +
                                            addon["count"].number() * steps
                                    ),
                                "bonus" to
                                    JsonPrimitive(
                                        rows[index]["bonus"].number() +
                                            addon["bonus"].number() * steps
                                    ),
                            )
                    )
            else
                rows.add(
                    JsonObject(
                        addon +
                            mapOf(
                                "count" to JsonPrimitive(addon["count"].number() * steps),
                                "bonus" to JsonPrimitive(addon["bonus"].number() * steps),
                            )
                    )
                )
        }
    val modifier = (if (rule["add_mod"] == JsonPrimitive(true)) readout.modifier else 0) +
        (if (option.kind == "heal") 0 else readout.spellModifiers.damageBonus)
    return rows.flatMapIndexed { index, row ->
        spellDiceTerms(row, metadata, option.kind, type, if (index == 0) modifier else 0, options.critical)
    }
}

/** Adds only the terms from one scaling step. The ability modifier belongs to the base formula. */
fun spellScalingTerms(option: SpellRuleOption, metadata: HandbookMetadata, damageType: Long? = null): List<SheetDamageTerm> =
    option.rule["addon"].arrayValue().map { it.objectValue() }.flatMap { row ->
        spellDiceTerms(row, metadata, option.kind, damageType, bonus = 0, critical = false, defaultCount = 0)
    }

private fun spellDiceTerms(
    row: JsonObject, metadata: HandbookMetadata, kind: String, type: Long?,
    bonus: Int, critical: Boolean, defaultCount: Int = 1,
): List<SheetDamageTerm> = buildList {
    val rawDie = row.text("dice_id")
    val die = metadata.suggests["1"].orEmpty().firstOrNull { it.id.toString() == rawDie }?.value ?: rawDie
    val sides = die.filter(Char::isDigit).toIntOrNull()
    val damageType = if (kind == "heal") null else (row["type"].referenceId() ?: type)?.let { id ->
        metadata.suggests["12"].orEmpty().firstOrNull { it.id == id }
    }
    val label = damageType?.value.orEmpty()
    val color = damageType?.color.orEmpty()
    val count = row["count"].number(defaultCount).takeIf { it != 0 } ?: defaultCount
    if (sides != null && count > 0) {
        val total = if (critical && kind != "heal") count * 2 else count
        add(SheetDamageTerm("${total}d$sides", label, color))
    }
    val flat = row["bonus"].number() + bonus
    if (flat != 0) add(SheetDamageTerm(flat.toString(), label, color))
}
