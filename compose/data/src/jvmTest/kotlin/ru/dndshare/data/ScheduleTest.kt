package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class ScheduleTest {
    private val dm = SessionView(Campaign("table","Путь","active"),"gm")
    private val player = dm.copy(myRole="player")
    private val rows = listOf(null,"2026-02-02","2026-06-03","2026-05-04","2026-04-04").mapIndexed { i,day ->
        Meeting(i+1L,i+1,"Шаг",day,46L+i,0,"2026-01-02T03:04:05Z")
    }

    @Test fun resolvesTodayAndLastMeetingLikeTheWeb() {
        val today = MeetingGroups(rows,"2026-05-04")
        assertEquals(4L,today.preferred?.id)
        assertEquals(listOf(2L,5L,4L,3L,1L),today.sections.flatMap { it.second }.map { it.id })
        assertEquals(5L,MeetingGroups(rows,"2026-04-20").preferred?.id)
        assertEquals(2L,MeetingGroups(rows,"2026-01-01").preferred?.id)
        assertEquals(1L,MeetingGroups(rows.take(1),"2026-05-04").preferred?.id)
        assertEquals(6,today.nextNumber)
        assertTrue(validDay("2024-02-29"))
        assertFalse(validDay("2025-02-29"))
        assertFalse(validDay("2026-2-29"))
    }

    @Test fun scheduleAccessIsSeparateFromJournalAndOwnerUpdatesCarryARevision() = runTest {
        val calls = mutableListOf<String>()
        val api = Transport { path,method,text ->
            calls += "$method $path " + text.orEmpty()
            if (method=="PATCH") Response(200,"""{"occurrences":[{"id":2,"sectionId":47,"number":11,"name":"Порт","date":"2026-03-16","changedAt":"B"}]}""")
            else Response(200,"""{"occurrences":[]}""")
        }
        val schedule = Schedule(api,Memory())
        assertFailsWith<IllegalArgumentException> { schedule.journal(player) }
        assertFailsWith<IllegalArgumentException> { schedule.save(player,null,1,"Старт","2026-12-20") }
        assertFailsWith<IllegalArgumentException> { schedule.remove(player,rows.first()) }
        assertFailsWith<IllegalArgumentException> { schedule.save(dm,null,2,"","2026-12-10") }
        assertTrue(calls.isEmpty())
        schedule.list(player)
        assertEquals(listOf("GET /api/sessions/table/occurrences "),calls)
        schedule.save(dm,rows[1],11,"Порт","2026-03-16")
        assertTrue(calls.last().startsWith("PATCH /api/sessions/table/occurrences/2 "))
        assertTrue(calls.last().contains("expectedChangedAt"))
        schedule.rememberSelection(dm,4)
        assertEquals(4L,schedule.selected(dm))
        schedule.append(dm,7,3)
        assertEquals("""POST /api/sessions/table/journal/scenario-items/7 {"occurrenceId":3}""",calls.last())
    }

    @Test fun resolvesSectionByBothKeysAndKeepsLocalDates() {
        val today=MeetingGroups(rows,"2026-05-04")
        assertEquals("Сегодня",today.status(rows[3]))
        assertEquals("Прошла",today.status(rows[1]))
        assertEquals("Без даты",today.status(rows.first()))
        assertEquals("Запланирована",today.status(rows[2]))
        assertEquals("Следующая",MeetingGroups(rows,"2026-05-03").status(rows[3]))
        assertEquals(4L,today.select(999L)?.id)
        assertEquals("29 февраля 2024",meetingDate("2024-02-29"))
        assertEquals("Дата не задана",meetingDate(""))
        val book=MeetingBook(rows,Json.parseToJsonElement("""{"journal":{"sections":[
            {"id":47,"occurrenceId":1,"events":[{}]},{"id":48,"occurrenceId":3,"events":[{},{}]}]}}""").jsonObject,null)
        assertNull(book.section(rows[0]))
        assertNull(book.section(rows[1]))
        assertEquals(2,book.count(rows[2]))
    }

    @Test fun lostSaveRechecksIdentityAndStaleDeletionNeverWrites()=runTest {
        val calls=mutableListOf<String>()
        val api=Transport { _,method,_ ->
            calls+=method
            if (method!="GET") Response(0) else Response(200,
                """{"occurrences":[{"id":2,"sectionId":47,"number":11,"name":"Порт","date":"2026-03-16","changedAt":"B","entryCount":2}]}""")
        }
        val repo=Schedule(api,Memory())
        val saved=repo.save(dm,null,11,"Порт","2026-03-16").single()
        assertEquals(listOf("POST","GET"),calls)
        assertEquals(2L,saved.id)
        assertEquals(409,assertFailsWith<Problem> { repo.remove(dm,saved.copy(entryCount=1)) }.status)
        assertTrue("DELETE" !in calls)
        assertFailsWith<Problem> { repo.save(dm,rows[2],11,"Порт","2026-03-16") }
        assertEquals(1,calls.count { it=="PATCH" })
    }

    @Test fun deletionUsesTheReviewedJournalVersion() = runTest {
        val calls=mutableListOf<String>()
        val doc="""{"occurrences":[{"id":2,"sectionId":47,"number":11,"name":"Порт","date":"2026-03-16",
            "changedAt":"B","editVersion":"abc123","entryCount":2}]}"""
        val schedule=Schedule(Transport { path,method,_ ->
            calls+="$method $path"
            if(method=="DELETE") Response(409) else Response(200,doc)
        },Memory())
        val row=schedule.list(dm).single()
        assertEquals(409,assertFailsWith<Problem> { schedule.remove(dm,row) }.status)
        assertEquals("DELETE /api/sessions/table/occurrences/2?expectedVersion=abc123",calls.last())
        assertEquals(409,assertFailsWith<Problem> { schedule.remove(dm,row.copy(editVersion="other")) }.status)
        assertEquals(1,calls.count { it.startsWith("DELETE") })
    }

    @Test fun journalPreservesRichFieldsAndChecksOrder() = runTest {
        val calls = mutableListOf<String>()
        val api=Journal(Transport { _,_,raw -> calls += requireNotNull(raw); Response(200,"{}") })
        val journal = Json.parseToJsonElement("""{"uuid":"a","graph":{"revision":3},"kind":"session"}""").jsonObject
        val row = Json.parseToJsonElement("""{"id":12,"type":"event","changedAt":"2026-01-01T10:00:00Z","payload":{"custom":true}}""").jsonObject
        assertFailsWith<IllegalArgumentException> { api.deleteSection(journal,10) }
        assertFailsWith<IllegalArgumentException> { api.event(journal,1,row,"dialog","Глава","","action") }
        api.event(journal,1,row,"event","Глава","Заметка","edit")
        assertEquals(row["payload"],Json.parseToJsonElement(calls.first()).jsonObject["payload"])
        assertTrue(calls.first().contains("expectedChangedAt"))
        api.reorder(journal,1,listOf(12,9,10),2,1)
        assertEquals("""{"entryIds":[12,10,9],"expectedEntryIds":[12,9,10]}""",calls.last())
    }
}
