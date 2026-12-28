package ru.dndshare.client.character.creation

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

internal fun applyCreationAttributes(
    context: CreationContext,
    feats: List<CreationFeatSelection>,
    values: MutableMap<String, JsonElement>,
): Map<String, Int> {
    val draft = context.draft
    val scoreInputs = creationScores(draft)
    val finalScores = linkedMapOf<String, Int>()
    val increases = feats.flatMap { selection ->
        featAbilityBonuses(selection.item, selection.choices).map { it to "feat:${selection.uid}" }
    }
    for ((index, stat) in creationStats.withIndex()) {
        val base = scoreInputs[stat] ?: 10
        val bonus =
            if (draft.version == "2024") draft.backgroundAsi[stat] ?: 0
            else
                context.raceOffers.sumOf { row ->
                    row["asi"].arrayValue().sumOf { value ->
                        val asi = value.objectValue()
                        if (asi["ability"].number() == index + 1) asi["bonus"].number() else 0
                    }
                } +
                    if (stat in context.picked("asi"))
                        context.raceChoice("asi_choice")["bonus"].number(1)
                    else 0
        val bonuses = mutableListOf<JsonElement>()
        if (bonus != 0)
            bonuses.add(
                buildJsonObject {
                    put(
                        "name",
                        context.item(if (draft.version == "2024") "background" else "race")?.name
                            ?: "Происхождение",
                    )
                    put(
                        "title",
                        context.item(if (draft.version == "2024") "background" else "race")?.name
                            ?: "Происхождение",
                    )
                    put("value", bonus)
                    put("readonly", true)
                }
            )
        var score = base + bonus
        for ((increase, owner) in increases) {
            if (increase.stat != stat) continue
            val delta = increase.applyTo(score)
            if (delta > 0) {
                score += delta
                bonuses.add(increase.row(delta, owner))
            }
        }
        values[stat] = buildJsonObject {
            put(
                "value",
                buildJsonObject {
                    put("base", base)
                    put("bonuses", JsonArray(bonuses))
                },
            )
        }
        finalScores[stat] = score
    }
    return finalScores
}
