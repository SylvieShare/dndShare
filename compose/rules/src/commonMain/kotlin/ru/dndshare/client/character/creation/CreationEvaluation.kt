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
            else listOfNotNull(context.originFeat?.id)
        if (feat.id in opposite && feat.data["repeatable"] != JsonPrimitive(true))
            return listOf("Черта уже получена из другого источника.")
        return featLevelRequirements(feat, 1, category)
    }
}

data class SkillGrant(val name: String, val rank: Int)
data class SkillPreview(
    val ability: String, val rank: Int, val modifier: Int,
    val abilityBonus: Int, val trainingBonus: Int, val grants: List<SkillGrant>,
) {
    /** Each rank contributes only the increase over the preceding one. */
    fun breakdown(): List<Pair<String, Int>> {
        if (rank <= 0) return emptyList()
        val byRank = grants.groupBy { it.rank }
        var previous = 0
        return (byRank.keys + rank).filter { it in 1..rank }.sorted().map { level ->
            val title = if (level == 1) "Владение" else "Компетентность"
            val sources = byRank[level].orEmpty().map { it.name }.distinct().filterNot { it.equals(title, true) }
            val bonus = trainingBonus * level / rank
            val increase = bonus - previous
            previous = bonus
            (listOf(title) + sources).joinToString(" · ") to increase
        }
    }
}

fun CreationContext.skillPreviews(): Map<Long, SkillPreview> {
    val sources = mutableMapOf<Long,MutableSet<SkillGrant>>()
    val document = assembleCharacter(this, includePossessions = false, stableIds = true) { id,rank,name ->
        sources.getOrPut(id) { linkedSetOf() }.add(SkillGrant(name,rank))
    }
    val sheet = CharacterSheet("DND5",0,document,0,sourceVersion=draft.version)
    val rules = DndDerivedValues(sheet, items, metadata)
    return metadata.suggests["15"].orEmpty().mapNotNull { skill ->
        val stat = skillStat(skill.id) ?: return@mapNotNull null
        val rank = rules.skillRank(skill.id)
        val abilityBonus = abilityModifier(rules.score(stat))
        val trainingBonus = rank * rules.proficiency
        val grants = sources[skill.id].orEmpty() + rules.rules("skill_proficiency",
            RuleContext(kind = "skill_check", skill = skill.id, target = JsonPrimitive(skill.id))
        ).map { SkillGrant(it.sourceLabel,it.rule["rank"].number(1)) }
        skill.id to SkillPreview(stat, rank, abilityBonus + trainingBonus, abilityBonus, trainingBonus,
            grants.filter { it.name.isNotBlank() }.sortedBy { it.rank })
    }.toMap()
}
