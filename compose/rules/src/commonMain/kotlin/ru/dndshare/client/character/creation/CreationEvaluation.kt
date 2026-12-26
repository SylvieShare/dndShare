package ru.dndshare.client.character.creation

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

/** Eligibility uses the same producer as Save, without shop side effects or random preview keys. */
fun creationEvaluation(context: CreationContext): CharacterSheet =
    CharacterSheet(
        "DND5",
        0,
        assembleCharacter(context, includePossessions = false, stableIds = true),
        0,
        sourceVersion = context.draft.version,
    )

fun creationFeats(context: CreationContext): List<CatalogueItem> =
    creationFeatSelections(context, stableIds = true).map { it.item }

/** The class and scores may still change after the origin step. Only level and
 * category are invariant during creation. Recheck all prerequisites at finish. */
internal class CreationFeatRequirements(private val context: CreationContext, preview: CharacterSheet) {
    private val scores = creationStats.associateWith(preview::statScore)
    private val spellcasting = preview.values["spells"] is JsonObject
    private val category = "origin".takeIf { context.draft.version == "2024" }
    private val armor = context.metadata.suggests["3"].orEmpty().filter { suggestion ->
        preview.values["proficiencies"].objectValue()["Доспехи"].arrayValue().any {
            it.jsonPrimitive.content.equals(suggestion.value, true)
        }
    }.map { it.id }.toSet()

    fun check(feat: CatalogueItem) = featRequirements(feat, scores, 1, spellcasting, armor, category)

    fun blocked(feat: CatalogueItem, origin: Boolean): List<String> {
        val opposite = if (origin) context.picked("feats").mapNotNull(String::toLongOrNull)
            else listOfNotNull(context.item("background")?.data?.get("origin_feat_id").referenceId()
                ?: context.picked("originFeat").firstOrNull()?.toLongOrNull())
        if (feat.id in opposite && feat.data["repeatable"] != JsonPrimitive(true))
            return listOf("Черта уже получена из другого источника.")
        return featLevelRequirements(feat, 1, category)
    }
}

data class SkillPreview(val ability: String, val rank: Int, val modifier: Int)

fun CreationContext.skillPreviews(): Map<Long, SkillPreview> {
    val rules = DndDerivedValues(creationEvaluation(this), items, metadata)
    return metadata.suggests["15"].orEmpty().mapNotNull { skill ->
        val stat = skillStat(skill.id) ?: return@mapNotNull null
        val rank = rules.skillRank(skill.id)
        val modifier = abilityModifier(rules.score(stat)) + rank * rules.proficiency
        skill.id to SkillPreview(stat, rank, modifier)
    }.toMap()
}
