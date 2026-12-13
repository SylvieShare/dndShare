package ru.dndshare.data

import kotlinx.serialization.json.*
import ru.dndshare.client.model.text

class Journal internal constructor(private val http: Transport) {
    suspend fun forCharacter(id: String) = http.json("/char/" + segment(id) + "/journal")

    suspend fun create(id: String) {
        http.call("/char/" + segment(id) + "/journals", "POST", buildJsonObject { put("name", "") })
    }

    suspend fun select(id: String, journalId: String) {
        http.call("/char/" + segment(id) + "/journal-source", "PUT",
            buildJsonObject { put("journalUuid", segment(journalId)) })
    }

    suspend fun addSection(id: String, title: String, date: String, action: String) {
        http.call("/journals/" + segment(id) + "/sections", "POST", buildJsonObject {
            put("title", title.trim())
            put("date", date.trim())
            put("clientActionId", action)
        })
    }

    suspend fun addEvent(journal: JsonObject, section: String, title: String, text: String, action: String) {
        val graph = journal.getValue("graph").jsonObject
        val path = "/journals/" + segment(journal.text("uuid")) + "/sections/" + segment(section) + "/entries"
        http.call(path, "POST", buildJsonObject {
            put("clientActionId", action)
            put("expectedGraphRevision", graph.getValue("revision"))
            put("type", "event")
            put("title", title.trim())
            put("desc", text)
            put("payload", buildJsonObject {})
            put("parentIds", buildJsonArray {})
        })
    }
}
