package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.text

val timedActionLabels = linkedMapOf(
    "rounds" to "Раунды", "minutes" to "Минуты", "hours" to "Часы",
    "days" to "Дни", "custom" to "Своё значение",
)
private val timeUnits = mapOf("rounds" to "раунд.", "minutes" to "мин.", "hours" to "ч.", "days" to "дн.")

fun featureActionLabel(kind: String): String = when (kind) {
    "action" -> "Действие"
    "bonus_action" -> "Бонусное действие"
    "reaction" -> "Реакция"
    "free" -> "Свободное действие"
    "special" -> "Особое действие"
    "timed" -> "Требует времени"
    else -> ""
}

fun actionTimeLabel(raw: JsonElement?, withCondition: Boolean = true): String {
    val time = raw.objectValue()
    val kind = time.text("kind")
    val value = when (kind) {
        "custom" -> time.text("text")
        in timeUnits -> time.text("value").ifBlank { "…" } + " " + timeUnits.getValue(kind)
        else -> featureActionLabel(kind).ifBlank { (raw as? JsonPrimitive)?.contentOrNull.orEmpty() }
    }
    return listOfNotNull(value.takeIf(String::isNotBlank),
        time.text("condition").trim().takeIf { withCondition && it.isNotBlank() }).joinToString(" · ")
}

data class ActionTimeDraft(val kind: String = "", val amount: String = "", val custom: String = "") {
    val error: String? get() = when (kind) {
        "" -> null
        "custom" -> "Укажите своё время выполнения.".takeIf { custom.isBlank() }
        in timeUnits -> "Укажите положительное целое время.".takeIf { (amount.trim().toLongOrNull() ?: 0L) <= 0 }
        else -> "Выберите время выполнения."
    }

    fun document(previous: JsonElement?): JsonElement {
        val problem = error
        require(problem == null) { problem.orEmpty() }
        if (kind.isEmpty()) return JsonNull
        val extra = previous.objectValue() - setOf("kind","value","text")
        return buildJsonObject {
            extra.forEach { (key,value) -> put(key,value) }
            put("kind",kind)
            if (kind == "custom") put("text",custom.trim())
            else put("value",amount.trim().toLong())
        }
    }

    companion object {
        fun read(raw: JsonElement?): ActionTimeDraft {
            val text = (raw as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
            if (text.isNotBlank()) return ActionTimeDraft("custom", custom = text)
            val row = raw.objectValue()
            return ActionTimeDraft(row.text("kind"),row.text("value"),row.text("text"))
        }
    }
}
