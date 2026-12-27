package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

val effectDurations = linkedMapOf(
    "manual" to "До ручного снятия", "rounds" to "Раунды", "minutes" to "Минуты",
    "hours" to "Часы", "days" to "Дни", "until_rest" to "До отдыха",
    "permanent" to "Постоянно", "custom" to "Особое условие",
)
val timedEffectDurations = setOf("rounds", "minutes", "hours", "days")

data class EffectDurationDraft(val kind: String, val value: String, val text: String) {
    constructor(raw: JsonObject): this(raw.text("kind").ifBlank { "manual" }, raw.text("value"), raw.text("text"))
    fun document(): JsonObject? {
        if (kind !in effectDurations) return null
        if (kind in timedEffectDurations && (value.toIntOrNull() ?: 0) <= 0) return null
        if (kind == "custom" && text.trim().length !in 1..200) return null
        return buildJsonObject {
            put("kind",kind)
            if (kind in timedEffectDurations) put("value",value.toInt())
            if (kind == "custom") put("text",text.trim())
        }
    }
}

fun JsonObject.effectLevel(item: CatalogueItem?) = get("params").objectValue()["level"].number(item?.data?.get("level").number())

fun JsonObject.adjustedEffect(item: CatalogueItem?, level: Int?, duration: EffectDurationDraft?): JsonObject {
    require(text("uid").isNotBlank() && get("effect_id").referenceId() != null)
    val fields = toMutableMap()
    if (level != null) {
        require(item != null && item.id == get("effect_id").referenceId() && item.typeId == 15L && item.data["level"].number() > 0)
        val cap = item.data["max_level"].number().takeIf { it > 0 } ?: 99
        require(level in 1..cap)
        fields["params"] = JsonObject(get("params").objectValue() + ("level" to JsonPrimitive(level)))
    }
    if (duration != null) fields["duration"] = requireNotNull(duration.document())
    return JsonObject(fields)
}

fun CharacterSheet.editEffect(original: JsonObject, replacement: JsonObject?, items: Map<Long, CatalogueItem>): List<SheetPatch> {
    val uid = original.text("uid")
    val states = values["states"].arrayValue()
    require(uid.isNotBlank() && states.singleOrNull { it.objectValue().text("uid") == uid } == original) {
        "Эффект изменился. Откройте настройки заново."
    }
    val path = sheetPath("values","states") + sheetSelector("uid",JsonPrimitive(uid))
    if (replacement != null) {
        require(replacement.text("uid") == uid && replacement["effect_id"] == original["effect_id"])
        return listOf(SheetPatch(path = path, value = replacement))
    }
    val follow = items[original["effect_id"].referenceId()]?.data?.get("on_end_effect").referenceId()
    require(follow == null || items[follow]?.typeId == 15L) { "Дождитесь загрузки следующего эффекта." }
    val kept = states.filterNot { it == original }
    val next = withStatusEndEffects(states, kept, items)
    return if (kept == next) listOf(SheetPatch("remove", path))
        else listOf(SheetPatch(path = sheetPath("values","states"), value = JsonArray(next)))
}
