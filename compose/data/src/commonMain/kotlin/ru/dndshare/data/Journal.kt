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

    private fun root(journal: JsonObject) = "/journals/" + segment(journal.text("uuid"))
    private fun positive(id: Long) = id.also { require(it > 0) }

    suspend fun editing(view: SessionView,journal: JsonObject,enabled: Boolean) {
        require(view.master && journal.text("sessionUuid") == view.session.uuid)
        http.call(root(journal)+"/settings","PATCH",buildJsonObject { put("playersCanEdit",enabled) })
    }

    suspend fun section(journal: JsonObject,id: Long,title: String,date: String) {
        require(journal.text("kind") != "session" && title.trim().length <= 160 && date.length <= 32)
        http.call(root(journal)+"/sections/"+positive(id),"PATCH",buildJsonObject {
            put("title",title.trim());put("date",date.trim())
        })
    }

    suspend fun deleteSection(journal: JsonObject,id: Long) {
        require(journal.text("kind") != "session")
        http.call(root(journal)+"/sections/"+positive(id),"DELETE")
    }

    suspend fun event(
        journal: JsonObject,section: Long,previous: JsonObject?,type: String,title: String,text: String,
        action: String,parents: List<Long> = emptyList(),
    ) {
        require(type in journalTypes.keys && title.trim().length <= 255 && text.length <= 20000)
        require(title.isNotBlank() || text.isNotBlank())
        val path = if (previous != null) root(journal)+"/entries/"+positive(previous.text("id").toLong())
            else root(journal)+"/sections/"+positive(section)+"/entries"
        val payload = buildJsonObject {
            put("type",type);put("title",title.trim());put("desc",text)
            put("payload",previous?.get("payload") ?: buildJsonObject {})
            if (previous != null) {
                require(previous.text("type") == type && previous.text("changedAt").isNotBlank())
                put("expectedChangedAt",previous.getValue("changedAt"))
            } else {
                put("clientActionId",action)
                put("expectedGraphRevision",journal.getValue("graph").jsonObject.getValue("revision"))
                put("parentIds",JsonArray(parents.distinct().map { JsonPrimitive(positive(it)) }))
            }
        }
        http.call(path,if (previous == null) "POST" else "PATCH",payload)
    }

    suspend fun deleteEntry(journal: JsonObject,id: Long) {
        http.call(root(journal)+"/entries/"+positive(id),"DELETE")
    }

    suspend fun reorder(journal: JsonObject,section: Long,ids: List<Long>,from: Int,to: Int) {
        require(from in ids.indices && to in ids.indices && from != to && ids.toSet().size == ids.size)
        val next = ids.toMutableList()
        next.add(to,next.removeAt(from))
        http.call(root(journal)+"/sections/"+positive(section)+"/entries/order","PUT",buildJsonObject {
            put("entryIds",JsonArray(next.map { JsonPrimitive(positive(it)) }))
            put("expectedEntryIds",JsonArray(ids.map(::JsonPrimitive)))
        })
    }
}

val journalTypes = linkedMapOf("event" to "Событие","battle" to "Бой","dialog" to "Диалог","quest" to "Задание",
    "newday" to "Новый день","header" to "Заголовок")
