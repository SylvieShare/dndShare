package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.*

class AdministrationTest {
    private val guest = User(500,"Reader")
    private val editor = guest.copy(roles = listOf("ERROR_REPORT_REVIEWER"))
    private val owner = guest.copy(roles = listOf("ADMIN"))

    @Test fun reviewerCanReplyAndArchiveButCannotChangePermissionsOrApprove() = runTest {
        val calls = mutableListOf<String>()
        val api = Transport { path,method,_ -> calls += "$method $path"; Response(200,"{}") }
        val reviewer = Administration(api,editor)
        val empty = Administration(api,guest)
        assertTrue(empty.sections.isEmpty())
        assertFailsWith<IllegalArgumentException> { empty.review() }
        assertFailsWith<IllegalArgumentException> { empty.answer(1,"Текст") }
        assertEquals(listOf(AdminSection.Reports),reviewer.sections)
        assertFailsWith<IllegalArgumentException> { reviewer.load(AdminSection.Gallery) }
        assertFailsWith<IllegalArgumentException> { reviewer.load(AdminSection.Users) }
        assertFailsWith<IllegalArgumentException> { reviewer.password(10,"test-only") }
        assertFailsWith<IllegalArgumentException> { reviewer.role(10,"ADMIN",true) }
        assertFailsWith<IllegalArgumentException> { reviewer.start("recount") }
        for (decision in ReportDecision.entries.filterNot { it == ReportDecision.Archive })
            assertFailsWith<IllegalArgumentException> { reviewer.decide(1,decision) }
        assertTrue(calls.isEmpty())
        reviewer.answer(4,"Ответ")
        reviewer.decide(4,ReportDecision.Archive)
        assertEquals(listOf("POST /api/error-report-review/reports/4/messages","POST /api/error-report-review/reports/4/archive"),calls)
    }

    @Test fun allowedAdminActionsAndPayloadsAreExplicit() = runTest {
        val calls = mutableListOf<String>()
        val api = Transport { path,method,raw -> calls += "$method $path $raw"; Response(200,"{}") }
        val admin = Administration(api,owner)
        assertFailsWith<IllegalArgumentException> { admin.role(2,"unknown",true) }
        assertFailsWith<IllegalArgumentException> { admin.password(3,"") }
        assertFailsWith<IllegalArgumentException> { admin.start("../example") }
        assertTrue(calls.isEmpty())
        admin.decide(1,ReportDecision.Approve)
        admin.role(10,"HANDBOOK_ADMIN",true)
        assertEquals("""PATCH /api/admin-panel/error-reports/1/approval {"approved":true}""",calls[0])
        assertEquals("""POST /api/admin-panel/users/10/roles {"role":"HANDBOOK_ADMIN"}""",calls[1])
        assertEquals("/api/admin-panel/error-reports/41/viewport-screenshot",admin.image(41,true))
        val resolved = buildJsonObject { put("status","RESOLVED") }
        assertTrue(ReportDecision.Archive in admin.decisions(resolved))
        assertTrue(ReportDecision.Archive !in admin.decisions(buildJsonObject { put("status","OPEN") }))
    }

    @Test fun reportExcludesQueryCredentialsAndInviteCodeAndRequiresDescription() = runTest {
        val guestIssue = UiIssue("/join/private-code?token=secret","mobile","android",16,27,390,915,"","Поле")
        val payload = guestIssue.payload()
        assertEquals("/join",payload.text("pageUrl"))
        assertFalse("private-code" in payload.toString() || "secret" in payload.toString())
        assertFalse("screenshot" in payload)
        assertFailsWith<IllegalArgumentException> { guestIssue.copy(description=" ").payload() }
        assertFailsWith<IllegalArgumentException> { guestIssue.copy(x=401).payload() }
        assertFailsWith<IllegalArgumentException> { guestIssue.copy(screenshot=ByteArray(2*1024*1024+1)).payload() }
        val api = Transport { path,method,raw ->
            assertEquals("/api/error-reports",path)
            assertEquals("POST",method)
            assertEquals(payload.toString(),raw)
            Response(201,"""{"id":91}""")
        }
        assertEquals(91L,IssueReporter(api).submit(guestIssue))
    }
}
