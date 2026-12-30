package ru.dndshare.client.character

import kotlin.random.Random
import kotlinx.serialization.json.*
import ru.dndshare.client.model.text

// Each confirmed die is already spent. Keep only the running totals and last
// face with the HP pool so closing the dialog cannot turn a roll into a preview.
internal const val shortRestKey = "short_rest_progress"

data class ShortRestProgress internal constructor(
    val spent: Map<String, Int>,
    val healed: Int,
    val lastDie: String,
    val face: Int,
    val modifier: Int,
    val applied: Int,
) {
    internal fun encode() = buildJsonObject {
        put("spent", JsonObject(spent.mapValues { JsonPrimitive(it.value) }))
        put("healed", healed)
        put("die", lastDie)
        put("face", face)
        put("modifier", modifier)
        put("applied", applied)
    }
}

fun CharacterSheet.shortRestProgress(): ShortRestProgress? {
    val raw = values["hp"].objectValue()[shortRestKey] as? JsonObject ?: return null
    val spent = raw["spent"].objectValue().mapValues { it.value.number() }
        .filter { (key, count) -> key.matches(Regex("d[0-9]{1,4}")) && count in 1..2000 }
    val last = raw.text("die")
    if (last !in spent || raw["face"].number() !in 1..last.drop(1).toInt()) return null
    return ShortRestProgress(spent, raw["healed"].number().coerceAtLeast(0), last,
        raw["face"].number(), raw["modifier"].number(), raw["applied"].number().coerceAtLeast(0))
}

data class HitDieSpend(val patch: SheetPatch, val event: SheetEvent)

fun DndDerivedValues.spendHitDie(
    name: String,
    die: (Int) -> Int = { Random.nextInt(1, it + 1) },
): HitDieSpend {
    require(sheet.templateName == "DND5")
    val hp = sheet.values["hp"].objectValue()
    val current = hp["current"].number().coerceAtLeast(0)
    val missing = hpMaximum() - current
    require(missing > 0) { "Хиты уже восстановлены." }
    val pool = sheet.hitPools().firstOrNull { it.die == name && it.remaining > 0 && it.sides in 2..1000 }
        ?: throw IllegalArgumentException("Кость хитов недоступна.")
    val before = sheet.shortRestProgress()
    val counts = before?.spent.orEmpty()
    require(counts.values.sum() < 2000) { "Завершите текущий отдых." }
    val modifier = metrics.stats.getValue("CON").modifier
    val rolled = rollDice("1" + name + signed(modifier), die)
    val applied = rolled.total.coerceIn(0, missing)
    val next = ShortRestProgress(counts + (name to ((counts[name] ?: 0) + 1)),
        ((before?.healed ?: 0).toLong() + applied).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
        name, rolled.dice.single(), modifier, applied)
    val value = JsonObject(hp.withCurrentHp(current + applied) + mapOf(
        "hitDice" to sheet.withHitPoolRemaining(pool, pool.remaining - 1),
        shortRestKey to next.encode(),
    ))
    val title = "Кость хитов $name"
    val result = SheetRollResult(title, "normal", rolled.dice, null, modifier,
        total = rolled.total, parts = rolled.parts, byType = rolled.byType, expression = rolled.formula)
    val event = diceEventData(SheetRollRequest(title, kind = "hit_die", formula = rolled.formula), result)
    return HitDieSpend(SheetPatch(path = sheetPath("values", "hp"), value = value), SheetEvent("dice_roll", title, event))
}
