package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

enum class DndCondition(val field: String) {
    Exhaustion("exhaustion"), Inspiration("inspiration");

    fun title(edition: String) = when (this) {
        Exhaustion -> "Истощение"
        Inspiration -> if (edition == "2024") "Героическое вдохновение" else "Вдохновение"
    }

    fun active(values: JsonObject): Boolean = when (this) {
        Exhaustion -> DndExhaustion.read(values[field]).level > 0
        Inspiration -> inspirationActive(values[field])
    }

    fun patch(value: JsonElement) = SheetPatch(path = sheetPath("values",field), value = value)
}

fun inspirationActive(value: JsonElement?): Boolean {
    val primitive = value as? JsonPrimitive ?: return false
    return primitive == JsonPrimitive(true) || primitive.doubleOrNull?.let { it.isFinite() && it > 0 } == true
}

fun JsonObject.dndConditionCount(): Int =
    get("states").arrayValue().count { it is JsonObject } + DndCondition.entries.count { it.active(this) }

@ConsistentCopyVisibility
data class DndExhaustion private constructor(val document: JsonObject, val level: Int, val maximum: Int) {
    fun customDescription(index: Int) =
        (document["effects"].arrayValue().getOrNull(index) as? JsonPrimitive)?.contentOrNull.orEmpty()

    fun description(index: Int, edition: String): String {
        val text = customDescription(index)
        if (text.isNotEmpty()) return text
        if (edition == "2024" && index in 0..4)
            return "−${(index + 1) * 2} к тестам d20; скорость −${(index + 1) * 5} фт."
        return defaultEffects.getOrNull(index) ?: "Уровень ${index + 1}"
    }

    fun withLevel(value: Int): DndExhaustion = read(JsonObject(document + ("level" to JsonPrimitive(value.coerceIn(0,maximum)))))

    fun withMaximum(value: Int): DndExhaustion {
        val max = value.coerceIn(1,20)
        val fields = document.toMutableMap()
        fields["max"] = JsonPrimitive(max)
        fields["level"] = JsonPrimitive(level.coerceAtMost(max))
        val entries = document["effects"] as? JsonArray
        if (entries != null) fields["effects"] = JsonArray(entries.take(max))
        return read(JsonObject(fields))
    }

    fun withDescription(index: Int, value: String): DndExhaustion {
        require(index in 0 until maximum)
        val original = document["effects"].arrayValue()
        val entries = List(maxOf(index + 1,original.size)) { at ->
            if (at == index) JsonPrimitive(value) else original.getOrNull(at) ?: JsonPrimitive("")
        }
        return read(JsonObject(document + ("effects" to JsonArray(entries))))
    }

    companion object {
        private val defaultEffects = listOf(
            "Помеха на проверки характеристик",
            "Скорость уменьшена вдвое",
            "Помеха на броски атаки и спасброски",
            "Максимум хитов уменьшен вдвое",
            "Скорость становится 0",
            "Смерть",
        )

        fun read(value: JsonElement?): DndExhaustion {
            val doc = value.objectValue()
            val maximum = doc["max"].number().takeIf { it > 0 }?.coerceAtMost(20) ?: 6
            val level = doc["level"].number().coerceIn(0,maximum)
            return DndExhaustion(doc,level,maximum)
        }
    }
}
