package ru.dndshare.client.red

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import kotlin.uuid.Uuid

fun redRoleSummary(values:JsonObject,names:Map<String,String>):String =
    values["roles"].arrayValue().filterIsInstance<JsonObject>().mapNotNull { row ->
        val key=row.text("key").takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val title=names[key]?.takeIf { it.isNotBlank() } ?: key
        listOf(title,row.text("rank")).filter(String::isNotBlank).joinToString(" · ")
    }.joinToString(" / ")

@Serializable
data class RedLine(val key: String, val count: Int, val pool: String = "general", val location: String = "")

@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
@Serializable
data class RedDraft(
    val step: Int = 0,
    val role: String = "solo",
    val method: String = "complete",
    val name: String = "",
    val language: String = "Русский",
    val home: String = "Твой дом",
    val life: Map<String, String> = emptyMap(),
    val roleLife: Map<String, String> = emptyMap(),
    val roleChoices: JsonObject? = null,
    val rolls: List<Int> = emptyList(),
    val stats: Map<String, Int> = emptyMap(),
    val skills: Map<String, Int> = emptyMap(),
    val specializations: Map<String, String> = mapOf("science" to "Биология", "play-instrument" to "Гитара"),
    val kit: Map<String, Int> = emptyMap(),
    val cart: List<RedLine> = emptyList(),
    val portrait: JsonObject? = null,
    val nativeRank:Int = nativeLanguageGrant,
    val extraSkills:List<StartingSpecialization> = emptyList(),
    // Draft-only. Two roles can use the same key for unrelated questions.
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val inactiveRoleLife: Map<String, Map<String, String>> = emptyMap(),
) {
    fun method(value:String)=if (value==method) this else resetBuild(value)
    private fun resetBuild(value:String) = copy(method = value, stats = emptyMap(), rolls = emptyList(),
        skills = emptyMap(), nativeRank = nativeLanguageGrant, extraSkills = emptyList())

    fun role(value: String): RedDraft {
        if (value == role) return this
        val previous = inactiveRoleLife - value - role
        return resetBuild(method).copy(
            role = value,
            roleLife = inactiveRoleLife[value].orEmpty(),
            inactiveRoleLife = if (roleLife.isEmpty()) previous else previous + (role to roleLife),
            roleChoices = null,
            kit = emptyMap(),
            // Purchases are independent of the starting kit. Only the complete
            // method has user-assigned scores, all other scores use role tables.
            stats = if (method == "complete") stats else emptyMap(),
        )
    }
}

/** Quick actions and the skill list request the same server roll.
 * The server derives the rank, effects, dice and total from its saved copy. */
fun redSkillRequest(actor:RedPlay,key:String,title:String,
                    row:JsonObject?=actor.skills.firstOrNull { it.text("key")==key })=buildJsonObject {
    require(key.isNotBlank() && (row.isNullOrEmpty() || row.text("key")==key))
    put("kind","check")
    put("title",title)
    put("skillKey",key)
    row?.text("uid")?.takeIf { it.isNotBlank() }?.let { put("skillUid",it) }
    actor.core.byKey[key]?.let { put("statKey",it.text("statKey")) }
}

/** A supplied difficulty is fixed by the action. The GM can set a difficulty
 * for open checks, but publication and Backup have their own success rules. */
fun JsonObject.redOptionalDifficulty():Boolean = this["dv"]==null && when(text("kind")) {
    "check","medicine","initiative" -> true
    "role" -> text("roleKey")=="rockerboy"
    else -> false
}

fun redRollOptions(request:JsonObject,luck:Int,available:Int,modifier:Int,difficulty:Int?):JsonObject {
    require(luck in 0..available.coerceIn(0,20) && modifier in -100..100)
    require(difficulty==null || difficulty in 0..200)
    return buildJsonObject {
        request.forEach { (key,value) -> put(key,value) }
        put("luck",luck)
        put("modifier",modifier)
        if (difficulty!=null) put("dv",difficulty)
    }
}

class RedCore(val data: JsonObject) {
    val profile = data["profile"].objectValue()
    val stats = data["stats"].arrayValue().map { it.jsonObject }
    val skills = data["skills"].arrayValue().map { it.jsonObject }
    val roles = data["templates"].arrayValue().map { it.jsonObject }
    val required = data["required"].arrayValue().map { it.jsonPrimitive.content }.toSet()
    val maxStat = profile["statMax"].number(8)
    val minStat = profile["statMin"].number(2)
    val statBudget = profile["statBudget"].number(62)
    val skillBudget = profile["skillBudget"].number(86)
    val maxSkill = profile["skillMax"].number(6)
    val byKey = skills.associateBy { it.text("key") }

    fun template(draft: RedDraft) = roles.single { it.text("key") == draft.role }
    fun roleChoices(draft: RedDraft): JsonObject = draft.roleChoices ?:
        template(draft)["doc"].objectValue()["values"].objectValue()["roles"].arrayValue().first().jsonObject["choices"].objectValue()

    fun allocation(draft: RedDraft)=RedAllocation.draft(draft.role,roleChoices(draft))

    fun updateRolePoints(draft: RedDraft, key: String, points: Int): RedDraft =
        draft.copy(roleChoices=allocation(draft).change(key,points))

    fun attributes(draft: RedDraft): Map<String, Int> {
        val tables = template(draft)["tables"].arrayValue()
        return stats.mapIndexed { index, stat ->
            val key = stat.text("key")
            val roll = draft.rolls.getOrNull(if (draft.method == "streetrat") 0 else index)
            key to if (draft.method == "complete") draft.stats[key] ?: if (key == "REF") 8 else 6
                else tables.getOrNull((roll ?: 1) - 1).objectValue()[key].number()
        }.toMap()
    }

    private fun templateSkills(draft: RedDraft): Map<String, Int> {
        val raw = template(draft)["doc"].objectValue()["values"].objectValue()["skills"].arrayValue()
        return raw.map { it.jsonObject }.filterNot {
            it.text("key") == "language" && it.text("specialization") != "Streetslang"
        }.associate { it.text("key") to it["rank"].number() }
    }

    fun minimums(draft: RedDraft): Map<String, Int> = when (draft.method) {
        "complete" -> required.associateWith { 2 }
        "edgerunner" -> templateSkills(draft).mapValues { 2 }
        else -> templateSkills(draft)
    }

    fun ranks(draft: RedDraft): Map<String, Int> {
        val minimums = minimums(draft)
        if (draft.method == "streetrat") return minimums
        val allowed = if (draft.method == "complete") byKey.keys else minimums.keys
        return allowed.associateWith { draft.skills[it] ?: minimums[it] ?: 0 }
    }

    fun skillCost(ranks: Map<String, Int>) = ranks.entries.sumOf { (key, rank) ->
        rank * skillPrice(key)
    }

    fun specialization(draft: RedDraft, key: String): String? = when (key) {
        "language" -> "Streetslang"
        "local-expert" -> draft.home.trim().ifBlank { "Твой дом" }
        else -> if (byKey[key]?.text("specializationKind").isNullOrBlank()) null else draft.specializations[key]?.trim()
    }

    private fun validRolls(draft:RedDraft,scores:Map<String,Int>) =
        draft.rolls.size == (if (draft.method=="streetrat") 1 else stats.size) &&
            draft.rolls.all { it in 1..10 } && (draft.stats.isEmpty() || draft.stats==scores)

    fun validate(draft: RedDraft, step: Int): String? {
        when (step) {
            0 -> return allocation(draft).issue
            1 -> if (draft.language.isBlank() || draft.language.trim().equals("Streetslang", true))
                return "Укажите родной язык, отличный от Streetslang."
            2 -> if (draft.method !in setOf("streetrat", "edgerunner", "complete")) return "Выберите метод создания."
            3 -> {
                val scores = attributes(draft)
                if (draft.method != "complete") {
                    if (!validRolls(draft,scores)) return "Бросьте кубики для характеристик."
                } else if (scores.values.any { it !in minStat..maxStat } || scores.values.sum() != statBudget)
                    return "Распределите ровно $statBudget очков характеристик."
            }
            4 -> {
                val ranks = ranks(draft)
                val minimum = minimums(draft)
                if (ranks.any { (key, level) -> level !in (minimum[key] ?: 0)..maxSkill })
                    return "Проверьте минимальные и максимальные значения навыков."
                val missing = ranks.keys.firstOrNull { key -> ranks.getValue(key) > 0 &&
                    !byKey[key]?.text("specializationKind").isNullOrBlank() && specialization(draft, key).isNullOrBlank() }
                if (missing != null) return "Укажите специализацию · " + byKey[missing]?.text("name")
                specializationIssue(draft,ranks)?.let { return it }
                if (draft.method != "streetrat" && skillCost(draft,ranks) != skillBudget) return "Распределите ровно $skillBudget очков навыков."
            }
            6 -> if (draft.name.isBlank()) return "Введите псевдоним."
        }
        return null
    }

    fun reviewLoadout(draft: RedDraft, items: List<CatalogueItem>): RedLoadoutReview = try {
        val result = redLoadout(draft, template(draft), attributes(draft), items, "validation", false)
        RedLoadoutReview(result.humanity, result.humanityLimit, result.slots)
    } catch (e: IllegalArgumentException) {
        RedLoadoutReview(issue = e.message ?: "Проверьте снаряжение.")
    } catch (e: IllegalStateException) {
        RedLoadoutReview(issue = e.message ?: "Проверьте снаряжение.")
    }

    fun assemble(draft: RedDraft, items: List<CatalogueItem>, incomplete: Boolean): JsonObject {
        require(items.isNotEmpty()) { "Дождитесь загрузки каталога RED." }
        val recipes = recipeSelection(draft, items)
        if (!incomplete) {
            require(recipes.issue == null) { recipes.issue.orEmpty() }
            for (step in 0..6) validate(draft, step)?.let { throw IllegalArgumentException(it) }
        }
        val template = template(draft)
        val rawScores = attributes(draft)
        // Partial creation keeps a valid underspend. Never turn a missing d10 into a roll of one.
        val resetStats = incomplete && if (draft.method=="complete")
            rawScores.values.any { it !in minStat..maxStat } || rawScores.values.sum()>statBudget
        else !validRolls(draft,rawScores)
        val scores = if (resetStats) rawScores.mapValues { minStat } else rawScores
        val ranks = ranks(draft)
        val resetSkills = incomplete && (validate(draft,1)!=null || ranks.values.any { it !in 0..maxSkill } ||
            specializationIssue(draft,ranks)!=null || skillCost(draft,ranks)>skillBudget)
        val safeRanks = if (resetSkills) minimums(draft) else ranks
        val space = Uuid.random().toString()
        val gear = redLoadout(draft, template, scores, items, space, incomplete)
        val doc = template.getValue("doc").jsonObject
        val values = doc.getValue("values").jsonObject.toMutableMap()
        values["identity"] = buildJsonObject {
            put("handle", draft.name.trim().ifBlank { "Новый персонаж" })
            put("avatar", draft.portrait ?: JsonNull)
        }
        values["roles"] = buildJsonArray {
            add(buildJsonObject {
                put("uid", Uuid.random().toString()); put("key", draft.role); put("rank", 4)
                val choices = if (recipes.issue == null) roleChoices(draft) else recipes.repairedChoices
                put("choices", if (incomplete && validate(draft.copy(roleChoices = choices), 0) != null)
                    JsonObject(emptyMap()) else choices)
            })
        }
        values["creation"] = buildJsonObject {
            put("method", draft.method); put("complete", !incomplete)
            put("statRolls", JsonArray(if (resetStats) emptyList() else draft.rolls.map(::JsonPrimitive)))
        }
        values["lifepath"] = buildJsonObject {
            put("general", JsonObject(draft.life.mapValues { JsonPrimitive(it.value) }))
            put("roleSpecific", JsonObject(draft.roleLife.mapValues { JsonPrimitive(it.value) }))
            put("contacts", JsonArray(emptyList())); put("notes", "")
        }
        values["stats"] = JsonObject(scores.mapValues { JsonPrimitive(it.value) })
        values["skills"] = buildJsonArray {
            fun entry(key: String, rank: Int, specialization: String?,uid:String=Uuid.random().toString()) = buildJsonObject {
                put("uid", uid); put("key", key); put("rank", rank)
                put("specialization", specialization?.let(::JsonPrimitive) ?: JsonNull)
            }
            for ((key, rank) in safeRanks) if (rank > 0) add(entry(key, rank, specialization(draft, key)))
            if (draft.language.isNotBlank() && !draft.language.trim().equals("Streetslang", true))
                add(entry("language", if (resetSkills) nativeLanguageGrant else draft.nativeRank, draft.language.trim()))
            if (!resetSkills) for (extra in draft.extraSkills)
                add(entry(extra.key,extra.rank,extra.name.trim(),extra.uid))
        }
        values["inventory"] = buildJsonObject {
            put("spaces", buildJsonArray { add(buildJsonObject { put("uid", space); put("name", "С собой") }) })
            put("entries", gear.inventory)
        }
        values["cyberware"] = buildJsonObject { put("installations", gear.implants) }
        values["netrunning"] = gear.net
        values["economy"] = JsonObject(values["economy"].objectValue() + ("cashEb" to JsonPrimitive(gear.cash)))
        val hp = 10 + 5 * ((gear.body + scores.getValue("WILL") + 1) / 2)
        for ((key, amount) in mapOf("health" to hp, "humanity" to gear.humanity, "luck" to scores.getValue("LUCK"))) {
            values[key] = JsonObject(values[key].objectValue() + ("current" to JsonPrimitive(amount)))
        }
        return JsonObject(doc + ("values" to JsonObject(values)))
    }
}
