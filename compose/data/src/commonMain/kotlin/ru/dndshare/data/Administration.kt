package ru.dndshare.data

import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import kotlin.io.encoding.Base64
import ru.dndshare.client.model.*
import ru.dndshare.client.character.*

enum class AdminSection(val route: String,val title: String) {
    Stats("stats","Статистика"), Users("users","Пользователи"), Logs("logs","Логи"),
    Jobs("jobs","Задачи"), Reports("error-reports","Ошибки страниц"), Gallery("ui-kit","UI-кит"),
}

enum class ReportDecision(val title: String) {
    Approve("Одобрить обработку"), Revoke("Отозвать одобрение"), Serious("Разрешить серьёзное изменение"),
    Archive("В архив"), Reopen("Открыть снова"), Delete("Удалить заявку"),
}

val accountRoles = mapOf(
    "ADMIN" to "Администратор", "HANDBOOK_ADMIN" to "Редактор справочника",
    "ERROR_REPORT_REVIEWER" to "Проверка заявок", "ERROR_REPORT_AUTO_APPROVE" to "Автоматическое одобрение заявок",
)

class Administration internal constructor(private val http: Transport, user: User?) {
    val admin = user?.roles?.contains("ADMIN") == true
    val reviewer = admin || user?.roles?.contains("ERROR_REPORT_REVIEWER") == true
    val sections = AdminSection.entries.filter { admin || (reviewer && it == AdminSection.Reports) }
    private val reviewRoot = "/error-report-review/reports"
    private val panelRoot = "/admin-panel/error-reports"
    private fun valid(id: Long) = id.also { require(it > 0) }
    private fun report(id: Long, review: Boolean = !admin): String {
        require(if (review) reviewer else admin)
        return (if (review) reviewRoot else panelRoot) + "/" + valid(id)
    }

    suspend fun load(section: AdminSection, offset: Int = 0): JsonObject {
        require(section in sections && offset in 0..1000000)
        return when (section) {
            AdminSection.Gallery -> JsonObject(emptyMap())
            AdminSection.Stats -> http.json("/admin-panel/stats")
            AdminSection.Users -> http.json("/admin-panel/users")
            AdminSection.Logs -> http.json("/admin-panel/logs")
            AdminSection.Reports -> if (admin) http.json("$panelRoot?limit=100&offset=$offset") else review()
            AdminSection.Jobs -> coroutineScope {
                val jobs = async { http.json("/admin-panel/jobs/available") }
                val runs = http.json("/admin-panel/jobs")
                JsonObject(jobs.await() + runs)
            }
        }
    }

    suspend fun review(): JsonObject {
        require(reviewer)
        return http.json(reviewRoot)
    }

    suspend fun role(id: Long, code: String, enable: Boolean) {
        require(admin && code in accountRoles)
        val route = "/admin-panel/users/${valid(id)}/roles"
        if (enable) http.call(route,"POST",buildJsonObject { put("role",code) })
        else http.call("$route/$code","DELETE")
    }

    suspend fun password(id: Long, password: String) {
        require(admin && password.length in 4..256)
        http.call("/admin-panel/users/${valid(id)}/password","POST",buildJsonObject { put("password",password) })
    }

    suspend fun deleteLog(id: Long?) {
        require(admin)
        http.call("/admin-panel/logs" + (id?.let { "/" + valid(it) } ?: ""),"DELETE")
    }

    suspend fun start(code: String): JsonObject {
        require(admin)
        return http.json("/admin-panel/jobs/" + segment(code) + "/start","POST")
    }

    suspend fun cancel(id: Long) {
        require(admin)
        if (http.json("/admin-panel/jobs/${valid(id)}/cancel","POST")["cancelled"] != JsonPrimitive(true))
            throw Problem(409,"Эта задача уже завершена или не запущена.")
    }

    fun image(id: Long, viewport: Boolean) = "/api" + report(id) +
        if (viewport) "/viewport-screenshot" else "/screenshot"

    suspend fun answer(id: Long, message: String) {
        require(message.trim().length in 1..4000)
        http.call(report(id) + "/messages", "POST", buildJsonObject { put("message",message.trim()) })
    }

    fun decisions(row: JsonObject): List<ReportDecision> {
        if (!reviewer) return emptyList()
        val open = row.text("status") == "OPEN"
        val archived = row.text("status") == "ARCHIVED"
        return buildList {
            if (admin && open) add(if (row["approved"] == JsonPrimitive(true)) ReportDecision.Revoke else ReportDecision.Approve)
            if (admin && row["waitingForSeriousApproval"] == JsonPrimitive(true)) add(ReportDecision.Serious)
            if (row.text("status") == "RESOLVED") add(ReportDecision.Archive)
            if (admin && (archived || row.text("status") == "RESOLVED")) add(ReportDecision.Reopen)
            if (admin && row.text("status") != "IN_PROGRESS") add(ReportDecision.Delete)
        }
    }

    suspend fun decide(id: Long, decision: ReportDecision) {
        when (decision) {
            ReportDecision.Approve, ReportDecision.Revoke -> http.call(report(id,false) + "/approval","PATCH",
                buildJsonObject { put("approved", decision == ReportDecision.Approve) })
            ReportDecision.Serious -> {
                require(admin)
                http.call(report(id,true) + "/serious-approval","POST")
            }
            ReportDecision.Archive -> http.call(report(id,true) + "/archive","POST")
            ReportDecision.Reopen -> http.call(report(id,false) + "/reopen","POST")
            ReportDecision.Delete -> http.call(report(id,false),"DELETE")
        }
    }
}

data class UiIssue(
    val path: String, val platform: String, val client: String, val x: Int, val y: Int,
    val width: Int, val height: Int, val title: String, val description: String,
    val screenshot: ByteArray? = null,
    val viewport: Boolean = false,
) {
    internal fun payload(): JsonObject {
        require(description.trim().length in 1..4000 && title.trim().length <= 160)
        require(platform in listOf("mobile","tablet","desktop") && client in listOf("android","ios","web"))
        require(x in 0 until width && y in 0 until height)
        val plain = path.substringBefore('?').substringBefore('#').take(2048)
        val route = plain.trimStart('/').substringBefore('/')
        val page = if (route in setOf("join","screen","map-screen")) "/$route" else plain
        require(page.startsWith("/") && !page.startsWith("//"))
        return buildJsonObject {
            put("description", description.trim())
            if (title.isNotBlank()) put("title",title.trim())
            put("pageUrl",page)
            put("element", buildJsonObject {
                put("selector", "compose:${route.ifEmpty { "home" }}@$x,$y")
                put("platform",platform); put("client",client)
                put("renderer","compose")
                put("viewport", buildJsonObject { put("width",width); put("height",height) })
                put("point", buildJsonObject { put("x",x); put("y",y) })
            })
            if (screenshot != null) {
                require(screenshot.size in 8..(2*1024*1024-2))
                require(!viewport || client=="android" || client=="ios")
                put(if (viewport) "viewportScreenshot" else "screenshot","data:image/png;base64," + Base64.encode(screenshot))
            }
        }
    }
}

class IssueReporter internal constructor(private val http: Transport) {
    suspend fun submit(issue: UiIssue): Long {
        val result = http.json("/error-reports","POST",issue.payload())
        return result.text("id").toLongOrNull() ?: throw Problem(502,"Не удалось получить номер заявки.")
    }
}
