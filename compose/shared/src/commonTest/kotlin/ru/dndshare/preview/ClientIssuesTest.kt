package ru.dndshare.preview

import kotlin.test.*
import ru.dndshare.data.Problem

class ClientIssuesTest {
    @Test fun excludesRecordIdsQueriesPayloadsAndExpectedFailures() {
        val issues=ClientIssues { "/sessions/privateId?search=hidden" }
        issues.error("Действие",Problem(409,"Другой владелец"))
        assertTrue(issues.counts.isEmpty())
        repeat(2){issues.error("Действие",Problem(503,"sensitive message"))}
        assertEquals(2,issues.counts["sessions · Действие · HTTP 503"])
        repeat(60) { issues.browser(1,it,5) }
        assertEquals(30,issues.counts.size)
        assertFalse(issues.counts.keys.any { it.contains("private") || it.contains("hidden") || it.contains("sensitive") })
    }
}
