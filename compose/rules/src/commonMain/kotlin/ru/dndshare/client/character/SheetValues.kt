package ru.dndshare.client.character

import kotlinx.serialization.json.*
import kotlin.math.floor
import ru.dndshare.client.character.creation.creationStats
import ru.dndshare.client.model.CatalogueItem
import ru.dndshare.client.model.text

fun JsonElement?.number(default: Int = 0): Int = (this as? JsonPrimitive)?.intOrNull ?: default
fun JsonElement?.objectValue(): JsonObject = this as? JsonObject ?: JsonObject(emptyMap())
fun JsonElement?.arrayValue(): List<JsonElement> = (this as? JsonArray).orEmpty()
fun JsonElement.bonusRow(): JsonObject = if (this is JsonObject) this else buildJsonObject { put("value", this@bonusRow) }
fun JsonElement?.bonusTotal(): Int = arrayValue().sumOf { if (it is JsonObject) it["value"].number() else it.number() }
fun JsonObject.label(): String = text("name").ifBlank { text("title") }.ifBlank { text("value") }
fun signed(value: Int): String = if (value >= 0) "+$value" else value.toString()
/** Mirror Go Evaluate. Only an absent score uses the old 1-based modifier map.
 * An explicit score block without a base starts at ten, even if a legacy modifier remains. */
internal fun Map<String, JsonElement>.storedAbility(id: String): JsonElement {
    val raw = this[id].objectValue()["value"]
    if (raw is JsonObject && (raw["base"] == null || raw["base"] == JsonNull))
        return JsonObject(raw + ("base" to JsonPrimitive(10)))
    if (raw != null && raw != JsonNull) return raw
    val index = creationStats.indexOf(id)
    val modifier = if (index < 0) 0 else this["stats"].objectValue()[(index + 1).toString()].number()
    return JsonPrimitive(10 + 2 * modifier)
}

fun CharacterSheet.statScore(id: String): Int {
    val value = values.storedAbility(id)
    return if (value is JsonObject) value["base"].number(10) + value["bonuses"].bonusTotal() else value.number(10)
}
fun abilityModifier(value: Int): Int = floor((value - 10) / 2.0).toInt()
/** Match Go MaximumHP even when a manual penalty exceeds the base. */
fun CharacterSheet.hpMaximum(items: Map<Long, CatalogueItem> = emptyMap()): Int {
    val max = values["hp"].objectValue()["max"]
    val stored = if (max is JsonObject) max["base"].number() + max["bonuses"].bonusTotal() else max.number()
    return (stored + featureHpBonus(this, items)).coerceAtLeast(0)
}

internal fun JsonObject.withCurrentHp(next: Int): JsonObject {
    val previous = this["current"].number()
    if (previous == next) return this
    return buildJsonObject {
        for ((key, value) in this@withCurrentHp) put(key, value)
        put("current", next)
        if (previous <= 0 && next > 0) {
            for (key in listOf("ds_success", "ds_failure"))
                if (this@withCurrentHp[key].number() != 0) put(key, 0)
        }
    }
}
fun CharacterSheet.proficiency(): Int {
    val prof = values["prof_bonus"].objectValue()
    val level = values["lvl"].objectValue()["level"].number(1).coerceIn(1, 20)
    return (if (prof["auto"] == JsonPrimitive(false)) prof["v"].number(2) else (level + 3) / 4 + 1) + prof["bonuses"].bonusTotal()
}
fun CharacterSheet.subtitle(): String = if (templateName == "VTM20") values.text("persona") else
    listOf(values["race"].objectValue().label(), values["classes"].arrayValue().map { it.objectValue().label() }
        .filter(String::isNotBlank).joinToString(" / ")).filter(String::isNotBlank).joinToString(" · ")

fun CharacterSheet.manualStatPatch(id: String, value: Int): SheetPatch {
    val current = values[id].objectValue()
    val numeric = current["value"]
    return if (numeric is JsonObject) SheetPatch(path = sheetPath("values", id, "value", "base"), value = JsonPrimitive(value))
    else SheetPatch(path = sheetPath("values", id), value = JsonObject(current + ("value" to buildJsonObject {
        put("base", value); put("bonuses", JsonArray(emptyList()))
    })))
}

fun CharacterSheet.hpPatches(current: Int, temp: Int, maximumBase: Int): List<SheetPatch> {
    val hp = values["hp"].objectValue()
    val maximum = hp["max"]
    val oldBase = if (maximum is JsonObject) maximum["base"].number() else maximum.number()
    val patches = mutableListOf<SheetPatch>()
    for ((key, value) in hp.withCurrentHp(current)) {
        if (hp[key] != value) patches += SheetPatch(path = sheetPath("values", "hp", key), value = value)
    }
    if (temp != hp["temp"].number()) patches += SheetPatch(path = sheetPath("values", "hp", "temp"), value = JsonPrimitive(temp))
    if (maximumBase != oldBase) {
        val history=appendHealthHistory(hp,buildJsonObject {
            put("kind","manual");put("gain",maximumBase-oldBase)
        })
        patches += SheetPatch(path=sheetPath("values","hp","history"),value=history)
        patches += if (maximum is JsonObject) SheetPatch(path = sheetPath("values", "hp", "max", "base"), value = JsonPrimitive(maximumBase))
        else SheetPatch(path = sheetPath("values", "hp", "max"), value = buildJsonObject { put("base", maximumBase); put("bonuses", JsonArray(emptyList())) })
    }
    return patches
}
