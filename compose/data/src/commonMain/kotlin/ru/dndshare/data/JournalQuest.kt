package ru.dndshare.data

import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

data class JournalGoal(val id: String, val text: String, val done: Boolean, val extra: JsonObject = buildJsonObject {}) {
    fun json() = JsonObject(extra + buildJsonObject {
        put("id", id)
        put("text", text.trim())
        put("done", done)
    })
}

data class JournalQuest(val goals: List<JournalGoal>, val reward: String) {
    val completed get() = goals.count { it.done }
    val valid get() = reward.length <= 2000 && goals.size <= 100 && goals.distinctBy { it.id }.size == goals.size &&
        goals.all { it.id.isNotBlank() && it.id.encodeToByteArray().size <= 100 && it.text.isNotBlank() && it.text.length <= 500 }
    fun append() = copy(goals = goals + JournalGoal(Uuid.random().toString(), "", false))
    fun replace(goal: JournalGoal) = copy(goals = goals.map { if (it.id == goal.id) goal else it })
    fun remove(goal: JournalGoal) = copy(goals = goals.filterNot { it.id == goal.id })

    fun payload(previous: JsonObject): JsonObject {
        require(valid) { "Проверьте пункты задания и награду." }
        val fields = previous["quest"].objectValue() + buildJsonObject {
            put("objectives", JsonArray(goals.map { it.json() }))
            put("reward", reward)
        }
        val merged = JsonObject(previous + ("quest" to JsonObject(fields)))
        require(merged.toString().encodeToByteArray().size <= 100000) { "Сократите текст задания." }
        return merged
    }

    companion object {
        fun read(entry: JsonObject): JournalQuest {
            val quest = entry["payload"].objectValue()["quest"].objectValue()
            val goals = quest["objectives"].arrayValue().map {
                val row = it.objectValue()
                JournalGoal(row.text("id"), row.text("text"), row["done"] == JsonPrimitive(true), row)
            }
            return JournalQuest(goals, quest.text("reward"))
        }
    }
}
