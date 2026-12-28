package ru.dndshare.data

import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.*

class AdministrationTest {
    private val guest = User(500,"Reader")
    private val editor = guest.copy(roles = listOf("ERROR_REPORT_REVIEWER"))
    private val owner = guest.copy(roles = listOf("ADMIN"))

    private val reviewOnly=Response(200,"""{"auth":true,"user":{"id":7,"login":"alice","roles":["ERROR_REPORT_REVIEWER"]}}""")
    private val plain=Response(200,"""{"auth":true,"user":{"id":7,"login":"alice"}}""")

    @Test fun revokedAdminPreservesPersonalWorkAndStopsOldWorkspace() = runTest {
        for (status in listOf(401,403)) {
            val db=Memory()
            var auth=alice
            val calls=mutableListOf<String>()
            val (client,workspace)=login(Transport { path,_,_ ->
                calls+=path
                when {
                    path.endsWith("checkAuth") -> auth
                    path.endsWith("/reports") -> Response(200,"{}")
                    else -> Response(status)
                }
            },db)
            db.rows["account:7:form:admin:word"]="secret"
            db.rows["account:7:form:personal"]="draft"
            db.rows["account:7:sheet:hero"]="pending"
            auth=reviewOnly
            assertFailsWith<CancellationException> { workspace.administration.load(AdminSection.Users) }
            val state=client.account.state.value
            assertEquals(7L,state.user?.id)
            assertFalse(state.admin)
            assertTrue(state.reviewer)
            assertNull(db.rows["account:7:form:admin:word"])
            assertEquals("draft",db.rows["account:7:form:personal"])
            assertEquals("pending",db.rows["account:7:sheet:hero"])
            assertFailsWith<CancellationException> { workspace.administration.deleteLog(null) }
            assertFalse(calls.any { it.endsWith("/logs") })
            val limited=client.workspace(state).administration
            assertEquals(listOf(AdminSection.Reports),limited.sections)
            limited.review()
            assertEquals("/api/error-report-review/reports",calls.last())
            auth=plain
            client.account.refreshRoles(state.revision)
            assertFalse(client.account.state.value.reviewer)
            assertFailsWith<CancellationException> { limited.review() }
        }
    }

    @Test fun oldTabCannotUseOrRestoreRevokedRole() = runTest {
        val db=Memory()
        var auth=alice
        var waiting=false
        val started=CompletableDeferred<Unit>()
        val finish=CompletableDeferred<Unit>()
        val http=Transport { path,_,_ ->
            assertTrue(path.endsWith("checkAuth"))
            val result=auth
            if (waiting) { started.complete(Unit);finish.await() }
            result
        }
        val (a,old)=login(http,db)
        val (b,_)=login(http,db)
        waiting=true
        val late=launch { a.account.refreshRoles(a.account.state.value.revision) }
        started.await()
        waiting=false
        auth=plain
        b.account.refreshRoles(b.account.state.value.revision)
        finish.complete(Unit)
        late.join()
        assertFalse(a.account.state.value.admin)
        assertFalse(b.account.state.value.admin)
        assertFailsWith<CancellationException> { old.administration.load(AdminSection.Stats) }
        assertTrue(db.record<Profile>("profile")!!.user.roles.isEmpty())
    }

    @Test fun coldStartCannotRestoreRoleRevokedInAnotherWindow() = runTest {
        val db=Memory()
        var auth=alice
        val (active,_)=login(Transport { _,_,_ -> auth },db)
        val oldCheck=CompletableDeferred<Response>()
        val starting=Client(Transport { _,_,_ -> oldCheck.await() },db)
        val restore=launch(start=CoroutineStart.UNDISPATCHED) { starting.account.restore() }
        auth=plain
        active.account.refreshRoles(active.account.state.value.revision)
        oldCheck.complete(alice)
        restore.join()
        assertFalse(starting.account.state.value.admin)
        assertEquals(7L,starting.account.state.value.user?.id)
        assertTrue(db.record<Profile>("profile")!!.user.roles.isEmpty())
    }

    @Test fun selfDemotionAndFailedVerificationDoNotSignOut() = runTest {
        for (denied in listOf(true,false)) {
            var auth=alice
            val (client,workspace)=login(Transport { path,_,_ ->
                if (path.endsWith("checkAuth")) auth else {
                    auth=if (denied) Response(503) else plain
                    Response(if (denied) 401 else 204)
                }
            },Memory())
            assertFailsWith<CancellationException> { workspace.administration.role(7,"ADMIN",false) }
            assertEquals(7L,client.account.state.value.user?.id)
            assertFalse(client.account.state.value.admin)
        }
    }

    @Test fun cachedProfileDoesNotAuthorizePanelOffline() = runTest {
        val db=Memory()
        login(Transport { _,_,_ -> alice },db)
        val (client,workspace)=login(Transport { _,_,_ -> Response(0) },db)
        assertTrue(client.account.state.value.offline)
        assertEquals(7L,workspace.user?.id)
        assertFalse(client.account.state.value.admin)
        assertTrue(workspace.administration.sections.isEmpty())
    }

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

    @Test fun nativeViewportAndCropAreExclusiveAndPrivateLinksAreRedacted() {
        val bytes=byteArrayOf(-119,80,78,71,13,10,26,10)
        val native=UiIssue("/screen/secret?token=hidden#room","mobile","android",300,220,390,915,
            "Сцена","Ошибка",bytes,viewport=true)
        for (client in listOf("android","ios")) {
            for (route in listOf("join","screen","map-screen")) {
                val body=native.copy(path="/$route/private-key?token=hidden#room",client=client).payload()
                assertEquals("/$route",body.text("pageUrl"))
                assertTrue(body.text("viewportScreenshot").startsWith("data:image/png;base64,"))
                assertFalse("screenshot" in body)
                for (secret in listOf("private-key","hidden","room","outerHTML","value")) {
                    assertFalse(secret in body.toString())
                }
            }
        }
        val crop=native.copy(viewport=false).payload()
        assertTrue("screenshot" in crop)
        assertFalse("viewportScreenshot" in crop)
        assertFailsWith<IllegalArgumentException> { native.copy(client="web").payload() }
        val plain=native.copy(screenshot=null).payload()
        assertFalse("viewportScreenshot" in plain || "screenshot" in plain)
    }

    @Test fun reportImagesAndTransitionsFollowCurrentRole() = runTest {
        val calls=mutableListOf<String>()
        val network=Transport { path,method,_ -> calls+="$method $path";Response(204) }
        val review=Administration(network,editor)
        val admin=Administration(network,owner)
        assertEquals("/api/error-report-review/reports/7/viewport-screenshot",review.image(7,true))
        assertEquals("/api/admin-panel/error-reports/7/screenshot",admin.image(7,false))
        assertFailsWith<IllegalArgumentException> { Administration(network,guest).image(7,true) }
        assertFailsWith<IllegalArgumentException> { review.decide(7,ReportDecision.Reopen) }
        assertFailsWith<IllegalArgumentException> { review.decide(7,ReportDecision.Serious) }
        assertFailsWith<IllegalArgumentException> { review.decide(7,ReportDecision.Delete) }
        review.decide(7,ReportDecision.Archive)
        admin.decide(7,ReportDecision.Reopen)
        assertEquals(listOf("POST /api/error-report-review/reports/7/archive","POST /api/admin-panel/error-reports/7/reopen"),calls)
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
