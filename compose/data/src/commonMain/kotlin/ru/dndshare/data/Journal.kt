package ru.dndshare.data

import kotlinx.serialization.json.*
import ru.dndshare.client.model.text
import ru.dndshare.client.character.*

class Journal internal constructor(private val http: Transport) {
    suspend fun forCharacter(id: String, initialize: Boolean = false): JsonObject {
        val path = "/char/" + segment(id) + "/journal"
        val current = http.json(path)
        if (!initialize || current["journal"] != JsonNull || current["canSelectSource"] != JsonPrimitive(true))
            return current
        create(id)
        return http.json(path)
    }

    suspend fun create(id: String) {
        http.call("/char/" + segment(id) + "/journals", "POST", buildJsonObject { put("name", "") })
    }

    suspend fun select(id: String, journalId: String) {
        http.call("/char/" + segment(id) + "/journal-source", "PUT",
            buildJsonObject { put("journalUuid", segment(journalId)) })
    }

    suspend fun addSection(id: String, title: String, date: String, action: String): JsonObject {
        return http.json("/journals/" + segment(id) + "/sections", "POST", buildJsonObject {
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
        action: String,parents: List<Long> = emptyList(), quest: JournalQuest? = null,
        rows: List<JsonObject>? = null,
    ) {
        require(type in journalTypes.keys && title.trim().length <= 255 && text.length <= 20000)
        require(title.isNotBlank() || text.isNotBlank() || type == "quest" && quest?.goals?.isNotEmpty() == true ||
            type in setOf("dialog", "battle") && !rows.isNullOrEmpty())
        val prior = previous?.get("payload").objectValue()
        val contents = when {
            type == "quest" -> (quest ?: JournalQuest.read(previous.objectValue())).payload(prior)
            type == "dialog" && rows != null -> JsonObject(prior + ("dialogue" to JsonArray(rows.map(::journalLine))))
            type == "battle" && rows != null -> JsonObject(prior + ("combatants" to JsonArray(rows)))
            else -> prior
        }
        if (contents.toString().encodeToByteArray().size > 100000) throw Problem(400, "Сократите содержимое записи.")
        val path = if (previous != null) root(journal)+"/entries/"+positive(previous.text("id").toLong())
            else root(journal)+"/sections/"+positive(section)+"/entries"
        val payload = buildJsonObject {
            put("type",type);put("title",title.trim());put("desc",text)
            put("payload",contents)
            if (previous != null) {
                require(previous.text("type") == type && previous.text("changedAt").isNotBlank())
                put("expectedChangedAt",previous.getValue("changedAt"))
            } else {
                put("clientActionId",action)
                put("expectedGraphRevision",journal.getValue("graph").jsonObject.getValue("revision"))
                put("parentIds",JsonArray(parents.distinct().map { JsonPrimitive(positive(it)) }))
            }
        }
        if (previous == null) {
            http.call(path,"POST",payload)
            return
        }
        compareOnConflict(entryContent(payload), refresh = {
            val current = http.json(root(journal))["journal"].objectValue()
            require(current.text("uuid") == journal.text("uuid"))
            val group = current["sections"].arrayValue().filterIsInstance<JsonObject>()
                .single { it.text("id") == section.toString() }
            val latest = group["events"].arrayValue().filterIsInstance<JsonObject>()
                .single { it.text("id") == previous.text("id") && it.text("type") == type }
            entryContent(latest)
        }) { http.call(path,"PATCH",payload) }
    }

    private fun entryContent(row: JsonObject) = buildJsonObject {
        put("title",row.text("title"))
        put("desc",row.text("desc"))
        put("payload",row["payload"].objectValue())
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

fun journalSelection(sections: List<JsonObject>, remembered: Long?, today: String): Int {
    if (sections.isEmpty()) return -1
    val known = sections.indexOfFirst { remembered != null && it["id"].referenceId() == remembered }
    if (known >= 0) return known
    if (sections.none { it["occurrenceId"].referenceId() != null }) return sections.lastIndex
    val dated = sections.indices.filter { sections[it].text("date").isNotBlank() }
        .sortedWith(compareBy({ sections[it].text("date") }, { sections[it]["number"].number() }))
    val (past, upcoming) = dated.partition { sections[it].text("date") < today }
    return preferredDatedEntry(past, upcoming, today) { sections[it].text("date") } ?: sections.lastIndex
}

/** The scene editor uses left/right. The journal stores speaker/text and stable IDs. */
fun dialogueForEditor(entry: JsonObject): List<JsonObject> =
    entry["payload"].objectValue()["dialogue"].arrayValue().filterIsInstance<JsonObject>().map { row ->
        JsonObject(row + mapOf("left" to JsonPrimitive(row.text("speaker")), "right" to JsonPrimitive(row.text("text"))))
    }

internal fun journalLine(line: JsonObject): JsonObject = JsonObject((line - "left" - "right") + buildJsonObject {
    put("id", line.text("id"))
    put("speaker", line.text("left"))
    put("text", line.text("right"))
})
