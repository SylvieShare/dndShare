package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*

/** One catalogue projection drives the picker, eligibility preview and saved grant. */
data class TrainingChoice(
    val field: String,
    val title: String,
    val options: List<Suggest>,
    val owned: Set<Long>,
    val complete: Boolean,
) {
    val exhausted get() = complete && options.isNotEmpty() && options.all { it.id in owned }
}

internal fun LevelAdvancement.trainingChoices(): List<TrainingChoice> {
    val item = charClass ?: return emptyList()
    if (oldClass != null || oldClasses.isEmpty()) return emptyList()
    val key = item.nameEn.orEmpty().trim().lowercase()
    val fields = when (key) {
        "bard" -> listOf("skill", "tool")
        "ranger", "rogue" -> listOf("skill")
        else -> return emptyList()
    }
    val derived = DndDerivedValues(sheet, references, metadata)
    return fields.map { kind ->
        val skill = kind == "skill"
        val rule = item.data[if (skill) "skill_choice" else "tool_prof_choice"].objectValue()
        val allowed = rule["from"].arrayValue().mapNotNull { it.referenceId() }.toSet()
        val options = metadata.suggests[if (skill) "15" else "5"].orEmpty().filter {
            (it.id in allowed || (skill && allowed.isEmpty())) && (!skill || skillStat(it.id) != null)
        }
        TrainingChoice(
            if (skill) "multiclassSkill" else "multiclassTool",
            if (skill) "Навык мультикласса" else "Музыкальный инструмент",
            options, options.filter { derived.choiceRank("$kind:${it.id}") > 0 }.map { it.id }.toSet(),
            options.map { it.id }.containsAll(allowed),
        )
    }
}

internal fun advancementProficiencies(
    plan: LevelAdvancement,
    values: MutableMap<String, JsonElement>,
    preview: Boolean = false,
) {
    val item = plan.charClass ?: return
    val proficiencies = values["proficiencies"].objectValue().toMutableMap()
    fun labels(bucket: String, labels: List<String>) {
        if (labels.isNotEmpty())
            proficiencies[bucket] =
                JsonArray(
                    (proficiencies[bucket].arrayValue() + labels.map(::JsonPrimitive)).distinct()
                )
    }
    if (plan.oldClass == null && plan.oldClasses.isNotEmpty()) {
        val key = item.nameEn.orEmpty().trim().lowercase()
        val grants = multiclassGrants[key].orEmpty()
        grants.forEach { (bucket, list) -> labels(bucket, list) }
        for (choice in plan.training) {
            if (choice.exhausted) continue
            val id = plan.input[choice.field].referenceId()
            val picked = choice.options.firstOrNull { it.id == id && it.id !in choice.owned }
            if (preview && picked == null) continue
            requireNotNull(picked) {
                when {
                    choice.options.isEmpty() || !choice.complete && choice.options.all { it.id in choice.owned } -> "${choice.title} · обновите справочник."
                    id in choice.owned -> "${choice.title} · персонаж уже владеет этим вариантом."
                    else -> "${choice.title} · выберите вариант из списка класса."
                }
            }
            if (choice.field == "multiclassTool") {
                labels("Инструменты", listOf(picked.value))
                continue
            }
            val stat = requireNotNull(skillStat(picked.id))
            val block = values[stat].objectValue()
            val skills = block["skills"].objectValue()
            val name = picked.id.toString()
            val row = JsonObject(skills[name].objectValue() + ("up" to JsonPrimitive(1)))
            values[stat] = JsonObject(block + ("skills" to JsonObject(skills + (name to row))))
        }
    }
    val oldSubclass = plan.oldClass?.get("subclass").referenceId()
    if (plan.subclassId != null && plan.subclassId != oldSubclass) {
        val data = plan.subclass?.data.objectValue()
        for ((field, bucket, type) in
            listOf(
                Triple("armor_prof", "Доспехи", "3"),
                Triple("weapon_prof", "Оружие", "4"),
                Triple("tool_prof", "Инструменты", "5"),
                Triple("languages", "Языки", "6"),
            )) {
            val ids = data[field].arrayValue().mapNotNull { it.referenceId() }
            labels(
                bucket,
                plan.metadata.suggests[type].orEmpty().filter { it.id in ids }.map { it.value },
            )
        }
    }
    if (proficiencies.isNotEmpty()) values["proficiencies"] = JsonObject(proficiencies)
}

private val multiclassGrants =
    mapOf(
        "barbarian" to
            mapOf(
                "Доспехи" to listOf("Щиты"),
                "Оружие" to listOf("Простое оружие", "Воинское оружие"),
            ),
        "bard" to mapOf("Доспехи" to listOf("Лёгкие доспехи")),
        "cleric" to mapOf("Доспехи" to listOf("Лёгкие доспехи", "Средние доспехи", "Щиты")),
        "druid" to mapOf("Доспехи" to listOf("Лёгкие доспехи", "Средние доспехи", "Щиты")),
        "fighter" to
            mapOf(
                "Доспехи" to listOf("Лёгкие доспехи", "Средние доспехи", "Щиты"),
                "Оружие" to listOf("Простое оружие", "Воинское оружие"),
            ),
        "monk" to mapOf("Оружие" to listOf("Простое оружие", "Короткие мечи")),
        "paladin" to
            mapOf(
                "Доспехи" to listOf("Лёгкие доспехи", "Средние доспехи", "Щиты"),
                "Оружие" to listOf("Простое оружие", "Воинское оружие"),
            ),
        "ranger" to
            mapOf(
                "Доспехи" to listOf("Лёгкие доспехи", "Средние доспехи", "Щиты"),
                "Оружие" to listOf("Простое оружие", "Воинское оружие"),
            ),
        "rogue" to
            mapOf(
                "Доспехи" to listOf("Лёгкие доспехи"),
                "Инструменты" to listOf("Воровские инструменты"),
            ),
        "warlock" to
            mapOf("Доспехи" to listOf("Лёгкие доспехи"), "Оружие" to listOf("Простое оружие")),
        "artificer" to
            mapOf(
                "Доспехи" to listOf("Лёгкие доспехи", "Средние доспехи", "Щиты"),
                "Инструменты" to listOf("Воровские инструменты", "Инструменты жестянщика"),
            ),
    )
