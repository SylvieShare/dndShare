package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

data class SpellTargetPolicy(
    val maximum: Int, val selfOnly: Boolean, val options: List<JsonObject>, val healing: Boolean,
) {
    val applicable get() = options.isNotEmpty() || healing

    internal fun resolveOption(input: JsonObject): String {
        require(applicable) { "Для этого заклинания доступна только ручная отметка." }
        val key = input.text("optionKey").ifBlank { options.singleOrNull()?.text("key").orEmpty() }
        if (options.isEmpty() && key.isBlank()) return ""
        val chosen = requireNotNull(options.singleOrNull { it.text("key") == key }) { "Выберите эффект." }
        require(chosen.text("condition").isBlank() || input["conditionsMet"] == JsonPrimitive(true)) {
            "Подтвердите выполнение условия эффекта."
        }
        return key
    }
}

fun spellTargetPolicy(item: CatalogueItem, level: Int): SpellTargetPolicy {
    val rule = item.data["application_targets"].objectValue()
    val self = rule["self_only"] == JsonPrimitive(true)
    val extra = (level - item.data["lvl"].number()).coerceAtLeast(0)
    val limit = rule["count"].number(1).coerceAtLeast(1).toLong() + extra * rule["per_slot"].number().coerceAtLeast(0).toLong()
    val heal = item.data["heal"].objectValue()
    return SpellTargetPolicy(if (self) 1 else limit.coerceAtMost(50).toInt(), self, spellApplicationOptions(item),
        heal["apply"] != JsonPrimitive(false) && heal["dices"].arrayValue().isNotEmpty())
}

fun spellOutputLimit(output: JsonObject, base: Int, level: Int): Int {
    val steps = (level - base).coerceAtLeast(0) / output["scaling_step"].number(1).coerceAtLeast(1)
    return (output["count"].number(1).toLong() + steps * output["per_slot"].number().coerceAtLeast(0).toLong())
        .takeIf { it in 1..999 }?.toInt() ?: 0
}

data class SpellTargets(val selected: List<String> = emptyList(), val dm: Int = 0) {
    val count get() = selected.size + dm
    fun canSelect(key: String, limit: Int) = key in selected || count < limit || limit == 1
    fun toggle(key: String, limit: Int): SpellTargets = when {
        key in selected -> copy(selected = selected - key)
        limit == 1 -> SpellTargets(listOf(key))
        count < limit -> copy(selected = selected + key)
        else -> this
    }
    fun forMaster(count: Int, limit: Int) = if (limit == 1 && count == 1) SpellTargets(dm = 1)
        else copy(dm = count.coerceIn(0, (limit - selected.size).coerceAtLeast(0)))
}
