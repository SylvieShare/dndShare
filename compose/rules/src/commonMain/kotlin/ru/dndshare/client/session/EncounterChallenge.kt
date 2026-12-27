package ru.dndshare.client.session

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.random.Random
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

@Serializable
data class ChallengeActor(
    val uid: String, val name: String, val charUuid: String? = null, val itemId: Long? = null,
    val letter: String = "", val color: String = "",
) {
    fun eventData() = buildJsonObject {
        if (charUuid == null) put("npcActor", buildJsonObject {
            put("uid", uid); put("name", name)
            if (letter.isNotBlank()) put("letter", letter)
            if (color.isNotBlank()) put("color", color)
        })
    }
}

@Serializable
data class ChallengeRoll(
    val actor: ChallengeActor, val plan: PreparedD20Roll? = null, val red: SheetRollResult? = null,
    val prior: JsonObject? = null,
) {
    init { require((plan == null) != (red == null)) }

    fun resolve(dice: List<Int>): SheetRollResult {
        if (red != null) return red
        val previous = prior?.get("roll")?.number()
        val rolls = if (previous == null) dice else listOf(previous) + dice
        return resolvePreparedD20(requireNotNull(plan), rolls)
    }

    fun record(result: SheetRollResult): JsonObject = buildJsonObject {
        val natural = result.selected ?: result.rolls.first()
        put("roll", natural)
        put("total", result.total)
        put("bonus", plan?.flat ?: result.bonus)
        if (red != null) put("sides", 10)
        else {
            put("extraTotal", result.total - natural - requireNotNull(plan).flat)
            put("extraParts", JsonArray(plan.bonusParts))
            if (result.rolls.size > 1) {
                put("rolls", JsonArray(result.rolls.map(::JsonPrimitive)))
                put("dropped", result.parts.first().getValue("dropped"))
            }
            if (prior != null) put("revision", prior["revision"].number() + 1)
        }
    }

    fun event(result: SheetRollResult, actionId: String) = buildJsonObject {
        put("clientActionId", actionId)
        put("type", "dice_roll")
        put("action", result.title)
        put("actorName", actor.name.take(160).dropLastWhile { it.isHighSurrogate() })
        put("visibility", "public")
        if (actor.charUuid != null) put("actorCharUuid", actor.charUuid)
        else actor.itemId?.let { put("actorItemId", it) }
        val payload = if (plan != null) diceEventData(plan.request, result) else buildJsonObject {
            put("system", "cyberpunk-red")
            put("result", diceResultData(result))
        }
        put("data", JsonObject(payload + actor.eventData()))
    }
}

fun extraChallengeRoll(actor: ChallengeActor, challenge: JsonObject, ability: Long, title: String, mode: String): ChallengeRoll {
    require(mode in setOf("advantage", "disadvantage") && ability in 1..6)
    require(challenge.text("system") != "cyberpunk-red")
    val prior = challenge["results"].objectValue().getValue(actor.uid).jsonObject
    require(prior["roll"].number() in 1..20 && prior["sides"].number(20) == 20)
    val kind = if (challenge["savingThrow"] == JsonPrimitive(true)) "saving_throw" else "ability_check"
    val request = SheetRollRequest(title, kind, ability, bonus = prior["bonus"].number())
    val parts = prior["extraParts"].arrayValue().filterIsInstance<JsonObject>()
    val plan = PreparedD20Roll(request, mode, request.bonus, emptyList(), prior["extraTotal"].number(), parts)
    return ChallengeRoll(actor, plan, prior = prior)
}

fun redChallengeRoll(actor: ChallengeActor, title: String, stat: Int, die: () -> Int = { Random.nextInt(1,11) }) =
    ChallengeRoll(actor, red = redStatRoll(title, stat, die))

fun redStatRoll(title: String, stat: Int, die: () -> Int = { Random.nextInt(1,11) }): SheetRollResult {
    val first = die()
    require(first in 1..10)
    val extra = if (first == 1 || first == 10) die().also { require(it in 1..10) } else 0
    val adjustment = if (first == 1) -extra else extra
    val parts = buildList {
        fun face(n: Int, sign: String) = buildJsonObject {
            put("kind", "dice"); put("n", 1); put("sides", 10); put("sign", sign)
            put("rolls", JsonArray(listOf(JsonPrimitive(n)))); put("sum", n)
        }
        add(face(first, "+"))
        if (extra != 0) add(face(extra, if (adjustment < 0) "-" else "+"))
        add(buildJsonObject {
            put("kind", "flat"); put("value", stat); put("sum", stat); put("sign", "+")
        })
    }
    val result = SheetRollResult(title, "normal", listOf(first), null, stat + adjustment,
        total = first + stat + adjustment, parts = parts, expression = "1d10+$stat")
    return result
}

val EncounterBoard.challenge: JsonObject? get() =
    (data["challenge"] as? JsonObject)?.takeIf { it["results"] is JsonObject }

fun EncounterBoard.clearChallenge() = EncounterBoard(JsonObject(data - "challenge"))
