package ru.dndshare.data

import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import kotlin.time.Instant

@Serializable
data class Meeting(
    val id: Long,val number: Int,val name: String,val date: String? = null,
    val sectionId: Long,val entryCount: Int = 0,val changedAt: String,val editVersion: String = "",
) {
    val title get() = "№$number · $name"
}

@Serializable
private data class MeetingList(val occurrences: List<Meeting> = emptyList())

internal fun validDay(value: String): Boolean {
    if (!value.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")) || value.startsWith("0000-")) return false
    return runCatching { Instant.parse(value + "T00:00:00Z").toString().take(10) == value }.getOrDefault(false)
}

internal fun <T> preferredDatedEntry(past: List<T>, upcoming: List<T>, today: String, date: (T) -> String?): T? =
    upcoming.firstOrNull()?.takeIf { date(it) == today } ?: past.lastOrNull() ?: upcoming.firstOrNull()

class MeetingGroups(rows: List<Meeting>,private val today: String) {
    private val sorted = rows.sortedWith(compareBy({ it.date ?: "9999-12-31" },{ it.number },{ it.id }))
    private val past = sorted.filter { !it.date.isNullOrEmpty() && it.date < today }
    private val upcoming = sorted.filter { !it.date.isNullOrEmpty() && it.date >= today }
    private val undated = sorted.filter { it.date.isNullOrEmpty() }
    val sections = listOf("Прошедшие" to past,"Следующая" to upcoming.take(1),
        "Будущие" to upcoming.drop(1),"Без даты" to undated).filter { it.second.isNotEmpty() }
    val preferred = preferredDatedEntry(past, upcoming, today) { it.date } ?: undated.lastOrNull()
    fun status(row: Meeting): String = when {
        row.date.isNullOrEmpty() -> "Без даты"
        row.date==today -> "Сегодня"
        row.date<today -> "Прошла"
        row.id==upcoming.firstOrNull()?.id -> "Следующая"
        else -> "Запланирована"
    }
    fun select(id: Long?): Meeting? = sorted.firstOrNull { it.id==id } ?: preferred
    val nextNumber = ((rows.maxOfOrNull { it.number } ?: 0) + 1).coerceIn(1,1_000_000)
}

/** Never bind a stale section to another meeting by just one of the two identifiers. */
class MeetingBook(val rows: List<Meeting>, val response: JsonObject, val previous: Long?) {
    val journal = response["journal"].objectValue()
    private val sections = journal["sections"].arrayValue().filterIsInstance<JsonObject>()
        .groupBy { it["occurrenceId"].referenceId() }
    fun section(row: Meeting) = sections[row.id]?.singleOrNull()?.takeIf { it["id"].referenceId()==row.sectionId }
    fun count(row: Meeting) = section(row)?.get("events")?.arrayValue()?.size ?: row.entryCount
}

private val monthNames = listOf("января","февраля","марта","апреля","мая","июня","июля","августа","сентября","октября","ноября","декабря")

fun meetingDate(date: String?,short: Boolean=false): String {
    if (date.isNullOrBlank() || !validDay(date)) return "Дата не задана"
    val (year,month,day) = date.split("-")
    val name = monthNames[month.toInt()-1]
    return day.toInt().toString()+" "+(if (short && name.length>4) name.take(3)+"." else name)+" "+year
}

class Schedule internal constructor(private val http: Transport,private val local: LocalStore,private val prior:PriorSession?=null) {
    private fun path(view: SessionView) = "/sessions/" + segment(view.session.uuid)
    private fun meetings(view: SessionView) = path(view) + "/occurrences"
    private fun key(view: SessionView) = "meeting:" + segment(view.session.uuid)
    private fun positive(id: Long) = id.also { require(it > 0) }

    suspend fun selected(view: SessionView):Long? {
        require(view.master)
        return local.read(key(view))?.toLongOrNull() ?: prior?.meeting(view)
    }
    suspend fun rememberSelection(view: SessionView,id: Long) {
        require(view.master)
        val name = key(view)
        local.replace(name,local.read(name),positive(id).toString())
    }
    suspend fun list(view: SessionView): List<Meeting> = http.get<MeetingList>(meetings(view)).occurrences
    suspend fun journal(view: SessionView): JsonObject {
        require(view.master)
        return http.json(path(view)+"/journal")
    }
    suspend fun book(view: SessionView): MeetingBook = coroutineScope {
        require(view.master)
        val rows=async { list(view) }
        val response=async { journal(view) }
        val previous=selected(view)
        val data=response.await()
        val document=data["journal"].objectValue()
        if (document.isNotEmpty() && (document.text("kind")!="session" || document.text("sessionUuid")!=view.session.uuid))
            throw Problem(409,"Дневник не относится к этой кампании.")
        MeetingBook(rows.await(),data,previous)
    }

    suspend fun save(view: SessionView,row: Meeting?,number: Int,title: String,date: String): List<Meeting> {
        require(view.master && number in 1..1_000_000 && title.trim().length in 1..160 && validDay(date))
        val endpoint = meetings(view) + if (row == null) "" else "/"+positive(row.id)
        val payload = buildJsonObject {
            put("number",number);put("name",title.trim());put("date",date)
            if (row != null) put("expectedChangedAt",row.changedAt.also { require(it.isNotBlank()) })
        }
        // The API has no clientActionId. Re-read a lost acknowledgement instead of submitting a second create.
        val rows = try {
            http.json(endpoint,if (row == null) "POST" else "PATCH",payload).let {
                WireJson.decodeFromJsonElement<MeetingList>(it).occurrences
            }
        } catch (failure: Problem) {
            if (failure.status!=0 && failure.status!=409 && failure.status !in 500..599) throw failure
            val actual = list(view)
            if (actual.none { it.number==number && it.name==title.trim() && it.date==date && (row==null || it.id==row.id) })
                throw failure
            actual
        }
        val match=rows.singleOrNull { it.number==number }
        if (match==null || match.name!=title.trim() || match.date!=date || row!=null && match.id!=row.id)
            throw Problem(409,"Встреча не подтверждена. Обновите календарь.")
        return rows
    }
    suspend fun remove(view: SessionView,row: Meeting): List<Meeting> {
        require(view.master)
        val latest=list(view)
        val current=latest.singleOrNull { it.id==row.id } ?: return latest
        if (current!=row) throw Problem(409,"Встреча или записи изменились. Проверьте раздел перед удалением.")
        val after=try {
            val response = http.json((meetings(view) + "/" + positive(row.id)).guardedBy(row.editVersion),"DELETE")
            WireJson.decodeFromJsonElement<MeetingList>(response).occurrences
        } catch (failure: Problem) {
            if (failure.status!=0 && failure.status!=404 && failure.status !in 500..599) throw failure
            val actual=list(view)
            if (actual.any { it.id==row.id }) throw failure
            actual
        }
        if (after.any { it.id==row.id }) throw Problem(409,"Удаление не подтверждено.")
        return after
    }
    suspend fun append(view: SessionView,item: Long,meeting: Long) {
        require(view.master)
        http.call(path(view) + "/journal/scenario-items/" + positive(item),"POST",
            buildJsonObject { put("occurrenceId",positive(meeting)) })
    }
}
