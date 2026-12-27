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
) {
    fun method(value:String)=if (value==method) this else resetBuild(value)
    private fun resetBuild(value:String) = copy(method = value, stats = emptyMap(), rolls = emptyList(),
        skills = emptyMap(), kit = emptyMap(), cart = emptyList())

    fun role(value:String) = if (value==role) this else resetBuild(method).copy(role = value, roleLife = emptyMap(), roleChoices = null)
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

fun redRollOptions(request:JsonObject,luck:Int,available:Int,modifier:Int,difficulty:Int?):JsonObject {
    require(luck in 0..available.coerceIn(0,20) && modifier in -99..99)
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

    fun updateRolePoints(draft: RedDraft, key: String, points: Int): RedDraft {
        val fields = roleChoices(draft).toMutableMap()
        require(key in roleCosts(draft.role) && points >= 0)
        fields[key] = JsonPrimitive(points)
        if (key == "pharmaceuticals")
            fields["knownRecipes"] = JsonArray(fields["knownRecipes"].arrayValue().take(points))
        val next = draft.copy(roleChoices = JsonObject(fields))
        require(validate(next, 0) == null)
        return next
    }

    fun toggleStartingRecipe(draft: RedDraft, recipe: CatalogueItem): RedDraft {
        val fields = roleChoices(draft)
        require("pharmaceuticals" in roleCosts(draft.role) && recipe.redKind == "pharmaceutical" &&
            recipe.redKey.isNotBlank() && !recipe.hidden)
        val known = fields["knownRecipes"].arrayValue().toList()
        val key = JsonPrimitive(recipe.redKey)
        val next = if (key in known) known - key else known + key
        require(next.size <= fields["pharmaceuticals"].number())
        return draft.copy(roleChoices = JsonObject(fields + ("knownRecipes" to JsonArray(next))))
    }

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
        rank * byKey[key]?.get("costMultiplier").number(1)
    }

    fun specialization(draft: RedDraft, key: String): String? = when (key) {
        "language" -> "Streetslang"
        "local-expert" -> draft.home.trim().ifBlank { "Твой дом" }
        else -> if (byKey[key]?.text("specializationKind").isNullOrBlank()) null else draft.specializations[key]?.trim()
    }

    fun roleBudget(draft: RedDraft) = if (draft.role == "tech") 8 else 4
    fun roleLimit(key: String) = if (key == "fumbleRecovery") 1 else 4

    fun validate(draft: RedDraft, step: Int): String? {
        when (step) {
            0 -> {
                val choices = roleChoices(draft)
                val costs = roleCosts(draft.role)
                val cap = roleBudget(draft)
                if (costs.any { (key, _) -> choices[key].number() !in 0..minOf(cap, roleLimit(key)) })
                    return "Неверный ранг способности роли."
                if (costs.entries.sumOf { (key, cost) -> cost * choices[key].number() } > cap)
                    return "Превышен бюджет роли."
                if (draft.role == "medtech" && choices["knownRecipes"].arrayValue().size > choices["pharmaceuticals"].number())
                    return "Слишком много рецептов."
            }
            1 -> if (draft.language.isBlank() || draft.language.trim().equals("Streetslang", true))
                return "Укажите родной язык, отличный от Streetslang."
            2 -> if (draft.method !in setOf("streetrat", "edgerunner", "complete")) return "Выберите метод создания."
            3 -> {
                val scores = attributes(draft)
                if (draft.method != "complete") {
                    if (draft.rolls.size != (if (draft.method == "streetrat") 1 else stats.size) ||
                        draft.rolls.any { it !in 1..10 }) return "Бросьте кубики для характеристик."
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
                if (draft.method != "streetrat" && skillCost(ranks) != skillBudget) return "Распределите ровно $skillBudget очков навыков."
            }
            6 -> if (draft.name.isBlank()) return "Введите псевдоним."
        }
        return null
    }

    fun loadoutIssue(draft:RedDraft,items:List<CatalogueItem>):String? = try {
        redLoadout(draft,template(draft),attributes(draft),items,"validation",false)
        null
    } catch (e:IllegalArgumentException) {
        e.message ?: "Проверьте снаряжение."
    } catch (e:IllegalStateException) {
        e.message ?: "Проверьте снаряжение."
    }

    fun assemble(draft: RedDraft, items: List<CatalogueItem>, incomplete: Boolean): JsonObject {
        if (!incomplete) {
            for (step in 0..6) validate(draft, step)?.let { throw IllegalArgumentException(it) }
        }
        val template = template(draft)
        val scores = attributes(draft)
        val safeRanks = if (incomplete && skillCost(ranks(draft)) > skillBudget) minimums(draft) else ranks(draft)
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
                put("choices", roleChoices(draft))
            })
        }
        values["creation"] = buildJsonObject {
            put("method", draft.method); put("complete", !incomplete)
            put("statRolls", JsonArray(draft.rolls.map(::JsonPrimitive)))
        }
        values["lifepath"] = buildJsonObject {
            put("general", JsonObject(draft.life.mapValues { JsonPrimitive(it.value) }))
            put("roleSpecific", JsonObject(draft.roleLife.mapValues { JsonPrimitive(it.value) }))
            put("contacts", JsonArray(emptyList())); put("notes", "")
        }
        values["stats"] = JsonObject(scores.mapValues { JsonPrimitive(it.value) })
        values["skills"] = buildJsonArray {
            fun entry(key: String, rank: Int, specialization: String?) = buildJsonObject {
                put("uid", Uuid.random().toString()); put("key", key); put("rank", rank)
                put("specialization", specialization?.let(::JsonPrimitive) ?: JsonNull)
            }
            for ((key, rank) in safeRanks) if (rank > 0) add(entry(key, rank, specialization(draft, key)))
            if (draft.language.isNotBlank() && !draft.language.trim().equals("Streetslang", true))
                add(entry("language", 4, draft.language.trim()))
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

fun roleCosts(role: String) = when (role) {
    "solo" -> mapOf("damageDeflection" to 2, "fumbleRecovery" to 4, "initiative" to 1,
        "precisionAttack" to 3, "spotWeakness" to 1, "threatDetection" to 1)
    "tech" -> mapOf("field" to 1, "upgrade" to 1, "fabrication" to 1, "invention" to 1)
    "medtech" -> mapOf("surgery" to 1, "pharmaceuticals" to 1, "cryosystem" to 1)
    else -> emptyMap()
}

val redRoleLabels = mapOf(
    "damageDeflection" to "Снижение урона", "fumbleRecovery" to "Восстановление", "initiative" to "Инициатива",
    "precisionAttack" to "Точность", "spotWeakness" to "Слабое место", "threatDetection" to "Обнаружение угроз",
    "field" to "Полевая работа", "upgrade" to "Улучшение", "fabrication" to "Производство", "invention" to "Изобретение",
    "surgery" to "Хирургия", "pharmaceuticals" to "Фармацевтика", "cryosystem" to "Криосистемы",
)
