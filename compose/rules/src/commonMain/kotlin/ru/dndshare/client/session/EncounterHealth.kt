package ru.dndshare.client.session

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

/** A missing catalogue record is not a million-hit-point monster. Allow manual repair. */
fun JsonObject.npcHealth(item: CatalogueItem? = null): HealthPools? {
    require(text("type") == "npc")
    val source = item?.takeIf { it.id == get("itemId").referenceId() && it.typeId == 6L }
    val max = get("override").objectValue()["hp"].number(source?.baseNpcHp() ?: 0)
    if (max !in 1..1_000_000) return null
    return HealthPools(get("hpCurrent").number(max).coerceAtLeast(0), max, get("hpTemp").number().coerceAtLeast(0))
}

private fun JsonObject.withHealth(hp: HealthPools, setMax: Boolean): JsonObject {
    require(text("type") == "npc" && hp.maximum in 1..1_000_000 && hp.current in 0..1_000_000 && hp.temporary in 0..1_000_000)
    return JsonObject(toMutableMap().apply {
        put("hpCurrent", JsonPrimitive(hp.current))
        put("hpTemp", JsonPrimitive(hp.temporary))
        if (setMax) put("override", JsonObject(get("override").objectValue() + ("hp" to JsonPrimitive(hp.maximum))))
        if (hp.current > 0) {
            put("hpDsSuccess", JsonPrimitive(0))
            put("hpDsFailure", JsonPrimitive(0))
        }
    })
}

fun EncounterBoard.applyHealth(id: String, expected: HealthPools, operation: HealthOperation, amount: Int,
                               item: CatalogueItem? = null): EncounterBoard = change(id) { row ->
    require(row.text("position") != "dead" && row.npcHealth(item) == expected) { "Хиты уже изменились." }
    val next = expected.project(operation, amount)
    if (next == null) row else row.withHealth(next, false)
}

fun EncounterBoard.editHealth(id: String, expected: JsonObject, hp: HealthPools): EncounterBoard = change(id) { row ->
    require(row == expected && hp.current <= hp.maximum)
    require(row.text("position") != "dead" || hp.current == 0)
    row.withHealth(hp, true)
}

/** Only a defeated player may return. Keep the saved tie and initiative, including a prepared reserve roll. */
fun EncounterBoard.returnPlayer(id: String, player: JsonObject): EncounterBoard = change(id) { row ->
    require(row.text("type") == "player" && row.text("position") == "dead")
    require(player["canOpenSheet"] == JsonPrimitive(true) && player.text("charUuid").isNotBlank())
    require(row["charId"].referenceId() != null && row["charId"].referenceId() == player["charId"].referenceId())
    require(row.text("charUuid").let { it.isBlank() || it == player.text("charUuid") })
    JsonObject(row.toMutableMap().apply {
        val stage = remove("defeatedOnScene") == JsonPrimitive(true)
        put("position", JsonPrimitive(if (stage) "combat" else "reserve"))
    })
}

fun EncounterBoard.reviveNpc(id: String, expected: JsonObject, amount: Int, item: CatalogueItem? = null): EncounterBoard =
    change(id) { row ->
        require(row == expected)
        val hp = requireNotNull(row.npcHealth(item))
        require(amount in 1..hp.maximum && (row.text("position") == "dead" || hp.current == 0))
        val next = row.withHealth(hp.copy(current = amount), false)
        if (row.text("position") != "dead") next else JsonObject(next.toMutableMap().apply {
            val stage = remove("defeatedOnScene") == JsonPrimitive(true)
            put("position", JsonPrimitive(if (stage) "combat" else "reserve"))
            if (!stage) put("initiative", JsonNull)
        })
    }

private fun CatalogueItem.baseNpcHp() = data["combat"].objectValue()["hp"].number(data["hp"].number())

fun CatalogueItem.npcFormula(): String = data["combat"].objectValue().text("hp_formula").ifBlank { data.text("hp_formula") }

fun JsonObject.npcFormula(item: CatalogueItem?): String = get("override").objectValue().text("hp_formula")
    .ifBlank { item?.takeIf { it.id == get("itemId").referenceId() && it.typeId == 6L }?.npcFormula().orEmpty() }

fun JsonObject.autoRollNpcHp() = get("combat").objectValue()["autoRollNpcHp"] == JsonPrimitive(true)

private fun String.healthExpression() = replace("(", "").replace(")", "")

/** Use the same signed term averages as the scenario editor. No random draws during composition. */
fun CatalogueItem.initialNpcHp(): Int {
    val base = baseNpcHp()
    if (base > 0) return base.coerceAtMost(1_000_000)
    val terms = runCatching { rollDice(npcFormula().healthExpression()) { 1 }.parts }.getOrNull() ?: return 1
    val average = terms.sumOf { term ->
        val value = if (term.text("kind") == "dice") term["n"].number() * (term["sides"].number() + 1) / 2
            else term["value"].number()
        if (term.text("sign") == "-") -value else value
    }
    return average.coerceIn(1, 1_000_000)
}

fun rollNpcHealth(formula: String, random: kotlin.random.Random = kotlin.random.Random.Default): DiceResult? =
    runCatching { rollDice(formula.healthExpression(), random) }.getOrNull()?.takeIf { it.total <= 1_000_000 }

fun EncounterBoard.rerollHealth(id: String, expected: JsonObject, result: DiceResult): EncounterBoard =
    change(id) { row ->
        require(row == expected && row.text("position") != "dead")
        val hp = result.total.coerceAtLeast(1)
        row.withHealth(HealthPools(hp, hp, 0), true)
    }
