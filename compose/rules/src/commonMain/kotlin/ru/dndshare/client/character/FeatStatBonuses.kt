package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*

/** The wizard, level-up and subsequent edits must cap the same ordered set of increases. */
internal data class FeatIncrease(val stat: String, val amount: Int, val maximum: Int, val title: String) {
    fun applyTo(score: Int): Int = amount.coerceIn(0, (maximum - score).coerceAtLeast(0))

    fun row(delta: Int, owner: String) = buildJsonObject {
        put("name", title)
        put("title", title)
        put("value", delta)
        put("readonly", true)
        put("sourceFeatKey", owner)
    }
}

internal fun featAbilityBonuses(item: CatalogueItem, choices: JsonObject): List<FeatIncrease> = buildList {
    val maximum = if (item.data.text("category") == "epic_boon") 30 else 20
    fun increase(ability: JsonElement?, amount: Int) {
        val stat = creationStats.getOrNull(ability.number() - 1) ?: return
        if (amount > 0) add(FeatIncrease(stat, amount, maximum, item.name.ifBlank { "Черта" }))
    }
    for (row in item.data["asi"].arrayValue().map { it.objectValue() })
        increase(row["ability"], row["bonus"].number())
    val asi = item.data["asi_choice"].objectValue()
    if (asi.isNotEmpty()) for (id in choices[asi.text("choice_key").ifBlank { "ability" }].arrayValue())
        increase(id, asi["bonus"].number())
    for (choice in itemChoices(item)) for (id in choices[choice.text("key")].arrayValue())
        increase(id, choice["ability_bonus"].number())
}

/** Only bonuses owned by this exact feat instance are replaced. Manual bonuses survive. */
fun featStatBonusPatches(
    sheet: CharacterSheet,
    before: JsonObject,
    after: JsonObject?,
    item: CatalogueItem?,
): List<SheetPatch> {
    val patches = mutableListOf<SheetPatch>()
    val previousKey = "feat:${before.text("uid").ifBlank { before.text("id") }}"
    val bonuses = if (item != null && after != null && after["requirements_met"] != JsonPrimitive(false))
        featAbilityBonuses(item, after["choices"].objectValue())
    else emptyList()
    for (stat in creationStats) {
        val block = sheet.values[stat].objectValue()
        val raw = sheet.values.storedAbility(stat)
        val value = if (raw is JsonObject) raw else buildJsonObject { put("base", raw.number(10)) }
        var next =
            value["bonuses"].arrayValue().filterNot {
                it.objectValue().text("sourceFeatKey") == previousKey
            }
        var total = value["base"].number(10) + JsonArray(next).bonusTotal()
        for (increase in bonuses) {
            if (increase.stat != stat) continue
            val bonus = increase.applyTo(total)
            if (bonus == 0) continue
            val owner = requireNotNull(after).text("uid").ifBlank { requireNotNull(item).id.toString() }
            next = next + increase.row(bonus, "feat:$owner")
            total += bonus
        }
        if (next != value["bonuses"].arrayValue())
            patches.add(
                SheetPatch(
                    path = sheetPath("values", stat),
                    value =
                        JsonObject(
                            block + ("value" to JsonObject(value + ("bonuses" to JsonArray(next))))
                        ),
                )
            )
    }
    return patches
}
