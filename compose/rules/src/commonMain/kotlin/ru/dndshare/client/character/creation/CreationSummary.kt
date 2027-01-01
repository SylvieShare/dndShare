package ru.dndshare.client.character.creation

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

private val shortAbilities = listOf("СИЛ","ЛОВ","ВЫН","ИНТ","МДР","ХАР")

data class CreationSummary(
    val badges: List<String>,
    val facts: List<Pair<String, String>>,
    val abilities: List<CatalogueItem>,
    val choices: List<String>,
)

fun CreationContext.appearanceHints(): JsonObject {
    val hints = rules["appearance"].arrayValue().map { it.objectValue() }
    for (item in listOfNotNull(item("subrace"), item("race"))) {
        val fields = item.data["appearance_hints"] as? JsonObject
        if (fields != null && fields.isNotEmpty()) return fields
        val match = hints.firstOrNull { it.text("name").isNotBlank() && item.name.contains(it.text("name"), true) }
        if (match != null) return match["fields"].objectValue()
    }
    return JsonObject(emptyMap())
}

/** Keep the class step scoped to its grants. The assembled character also
 * contains heritage and feat spells that belong to other steps. */
fun CreationContext.classSpellPreview(): List<CatalogueItem> =
    creationEvaluation(this).values["spells"].objectValue()["grants"].arrayValue()
        .mapNotNull { raw ->
            val grant = raw.objectValue()
            val source = grant["source"].objectValue()
            val owner = items[source["item_id"].referenceId()]
            if (source.text("kind") == "class" || owner?.typeId == 4L)
                items[grant["id"].referenceId()] else null
        }.distinctBy { it.id }

/** Display future heritage spells without adding them to a first-level sheet. */
fun CreationContext.originSpellLevels(): Map<Long,Int> {
    val levels = linkedMapOf<Long,Int>()
    for (feature in features(race = true, level = 20)) {
        for (raw in feature.data["granted_spells"].arrayValue()) {
            val grant = raw.objectValue()
            val id = grant["spell"].referenceId() ?: continue
            if (availableItem(id)?.typeId != 5L) continue
            val level = grant["level"].number(feature.data["level"].number(1)).coerceAtLeast(1)
            levels[id] = minOf(level, levels[id] ?: level)
        }
    }
    return levels.entries.sortedBy { it.value }.associate { it.key to it.value }
}

/** Use the same edition, book filter and level-one bindings as the sheet producer. */
fun CreationContext.summaryFor(candidate: CatalogueItem, selected: Boolean = false): CreationSummary {
    val race = candidate.typeId == 8L || candidate.typeId == 16L
    val job = candidate.typeId == 9L || candidate.typeId == 17L
    val child = candidate.typeId == 16L || candidate.typeId == 17L
    val parent = if (child) item(if (race) "race" else "charClass") else candidate
    val branch = when {
        child -> candidate
        !selected -> null
        race -> item("subrace")
        job -> item("subclass")
        else -> null
    }
    val data = candidate.data
    val sources = buildList {
        add(data)
        if (!child && branch != null) add(branch.data)
        if (!child && race && selected) variant?.let { add(it) }
    }
    val abilities = if (race || job) boundFeatures(race, parent?.id, branch?.id).filter { feature ->
        (!race || feature.data["choice_only"] != JsonPrimitive(true)) &&
            (!child || feature.data[if (race) "subrace_ids" else "subclass_ids"].arrayValue().isNotEmpty())
    } else emptyList()
    val options = if (!child && (race || job)) branches(candidate) else emptyList()
    fun refs(key: String) = sources.flatMap { it[key].arrayValue() }.mapNotNull { it.referenceId() }.distinct()
    fun stats(key: String) = refs(key).mapNotNull { statTitles.getOrNull(it.toInt() - 1) }
    fun names(key: String, kind: String) = refs(key).map { label(kind, it) }.filter { it.isNotBlank() }
    fun last(key: String) = sources.lastOrNull { it.text(key).isNotBlank() }?.text(key).orEmpty()
    val badges = buildList {
        val speed = last("speed")
        if (speed.isNotBlank()) add("$speed фт.")
        val sizes = sources.flatMap { it["variants"].arrayValue() }
            .mapNotNull { it.objectValue().text("size").takeIf(String::isNotBlank) }.distinct()
        val chosenSize = if (selected && race) variant?.text("size").orEmpty() else ""
        val size = chosenSize.ifBlank {
            if (sizes.size > 1) sizes.joinToString(" / ") else last("size").ifBlank { sizes.singleOrNull().orEmpty() }
        }
        if (size.isNotBlank()) add(size)
        if (data.text("creature_type").isNotBlank()) add(data.text("creature_type"))
        if (job && data.text("hit_die").isNotBlank()) add("Кость хитов · к" + data.text("hit_die").filter(Char::isDigit))
        if (race && draft.version != "2024") {
            val bonuses = sources.flatMap { it["asi"].arrayValue() }.map { it.objectValue() }
            for ((id, entries) in bonuses.groupBy { it["ability"].number() }) {
                val stat = shortAbilities.getOrNull(id - 1) ?: continue
                add(stat + " " + signed(entries.sumOf { it["bonus"].number() }))
            }
            val asi = sources.lastOrNull { it["asi_choice"] is JsonObject }?.get("asi_choice").objectValue()
            if (bonuses.isEmpty() && asi["count"].number() == 0 && (!selected || variant == null) &&
                sources.any { source -> source["variants"].arrayValue().any {
                    val option = it.objectValue()
                    option["asi"].arrayValue().isNotEmpty() || option["asi_choice"] is JsonObject
                } }) add("Характеристики зависят от варианта")
            if (asi["count"].number() > 0) add("+" + asi["bonus"].number(1) + " на выбор × " + asi["count"].number())
        }
        if (candidate.typeId == 11L) addAll(names("skills", "15"))
    }
    val facts = buildList {
        fun fact(title: String, values: List<String>) {
            if (values.isNotEmpty()) add(title to values.distinct().joinToString(", "))
        }
        fact("Ключевые характеристики", stats("primary_abilities"))
        fact("Характеристики", stats("ability_options"))
        fact("Спасброски", stats("saves"))
        fact("Языки", names("languages", "6"))
        fact("Навыки", names("skill_prof", "15"))
        fact("Доспехи", names("armor_prof", "3"))
        fact("Оружие", names("weapon_prof", "4"))
        if (selected && candidate.id == item("background")?.id) {
            val replacements = backgroundGrants.proficiencies
            val removed = replacements.mapNotNull { it.first }
            fact("Инструменты", refs("tool_prof").filterNot { it in removed }.map { label("5", it) } +
                replacements.map { it.second })
        } else fact("Инструменты", names("tool_prof", "5"))
        if (data.text("feature").isNotBlank()) add("Умение" to data.text("feature"))
        availableItem(data["origin_feat_id"].referenceId())?.takeIf { it.typeId == 7L }?.name?.let { add("Черта" to it) }
        val selectedLabels = if (selected) (features(true) + features(false)).flatMap { feature ->
            itemChoices(feature).flatMap { picked(feature.id.toString() + "|" + it.text("key")) }
        }.toSet() else emptySet()
        val spells = sources.flatMap { it.grantedSpellIds(1, selectedLabels) }.distinct()
        val spellNames = spells.mapNotNull { items[it]?.name }
        if (spells.size == spellNames.size) fact("Дарованные заклинания", spellNames)
        else add("Дарованные заклинания" to spells.size.toString())
        val level = data["subclass_level"].number(3)
        // Later archetypes have no selector on the first-level sheet.
        if (options.isNotEmpty() && (!selected || (job && level > 1))) {
            fact(if (race) "Разновидности" else "Архетипы · ур. $level", options.map { it.name })
        }
    }
    val choices = buildList {
        for ((key, title) in listOf("skill_choice" to "Навыки", "tool_prof_choice" to "Инструменты",
            "lang_choice" to "Языки", "feat_choice" to "Черты")) {
            val count = sources.lastOrNull { it[key] is JsonObject }?.get(key).objectValue()["count"].number()
            if (count > 0) add("$title × $count")
        }
        if (data["variants"].arrayValue().isNotEmpty()) add("Вариант")
        if (race && draft.version != "2024" && sources.any { it["asi_choice"].objectValue()["count"].number() > 0 })
            add("Характеристики")
        if (job && !child && (data["starting_kit"] is JsonObject ||
                data["starting_equipment"] is JsonObject || data["startingEquipment"] is JsonObject ||
                rules["equipment"].objectValue().containsKey(classRuleKey(candidate)))) add("Снаряжение")
        if (options.isNotEmpty() && job && data["subclass_level"].number(3) == 1) add("Архетип")
        val casting = data["spellcasting"].objectValue()
        if (casting["start_level"].number(1) <= 1 &&
            (casting["cantrips_known"].number() > 0 || casting["spells_known"].number() > 0)) add("Заклинания")
        if (abilities.any { itemChoices(it).isNotEmpty() || it.data["ability_selection"] is JsonObject }) add("Особенности")
    }
    return CreationSummary(badges.distinct(), facts, abilities, choices)
}
