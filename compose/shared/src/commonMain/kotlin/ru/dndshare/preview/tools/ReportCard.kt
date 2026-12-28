package ru.dndshare.preview.tools

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal val reportStatuses = mapOf("OPEN" to "Открыты","IN_PROGRESS" to "В работе",
    "RESOLVED" to "Исправлены","ARCHIVED" to "Архив")

@Composable
internal fun ReportCard(
    row: JsonObject,service: Administration,ask: (AdminOperation) -> Unit,refresh: () -> Unit,
) {
    val id = row.numberId()
    val title = row.text("title").ifEmpty { row.text("description").take(100) }
    var expanded by remember(id) { mutableStateOf(false) }
    val messages=row.records("messages")
    var answer by remember(id,messages.lastOrNull()?.text("id"),row.yes("waitingForAnswer")) { mutableStateOf("") }
    val status = when {
        row.yes("waitingForAnswer") -> "Нужен ответ"
        row.yes("waitingForSeriousApproval") -> "Нужно подтверждение"
        row.text("status") == "OPEN" -> if (row.yes("approved")) "В очереди" else "Ждёт одобрения"
        row.text("status") == "RESOLVED" -> "Исправлено"
        else -> reportStatuses[row.text("status")].orEmpty()
    }
    ShareTile(Modifier.fillMaxWidth()) {
        ShareValueRow("№$id · $status",if (expanded) "Свернуть" else "Открыть",onClick = { expanded = !expanded })
        Text(title,style = MaterialTheme.typography.titleMedium)
        ShareHint(row.text("userLogin").ifEmpty { "Гость" } + " · " + row.text("createdAt").take(16).replace('T',' '))
        if (expanded) {
            if (title != row.text("description")) Text(row.text("description"))
            ShareHint(row.text("pageUrl"))
            val element = row["element"].objectValue()
            ShareHint(listOf("client","platform","selector").map { element.text(it) }.filter { it.isNotBlank() }.joinToString(" · "))
            if (row.yes("hasScreenshot")) ReportAttachment(service,id,false)
            if (row.yes("hasViewportScreenshot")) ReportAttachment(service,id,true)
            row.text("resolution").takeIf { it.isNotBlank() }?.let { Text(it,color = Share.colors.success) }
            row.text("resolvedCommitSha").takeIf { it.isNotBlank() }?.let { ShareHint("Коммит " + it.take(12)) }
            row.text("seriousChangeReason").takeIf { it.isNotBlank() }?.let { Text(it) }
            for (message in messages) {
                val author=message.text("adminUserLogin").ifBlank { if (message.text("sender")=="AI") "Ассистент" else "Администратор" }
                ShareHint(listOf(author,message.text("createdAt").take(16).replace('T',' ')).filter { it.isNotBlank() }.joinToString(" · "))
                Text(message.text("message"))
            }
            if (row.yes("waitingForAnswer")) {
                val action = rememberAction()
                ShareField(answer,{ answer = it.take(4000) },Modifier.fillMaxWidth(),minLines = 2,
                    label = { Text("Ответ") })
                Feedback(action)
                ShareButton({ action.run { service.answer(id,answer); answer = ""; refresh() } },
                    enabled = answer.isNotBlank(),busy = action.busy) { Text("Отправить ответ") }
            }
            ReportDiagnostics(element)
            ReportTiming(row["timing"].objectValue())
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (decision in service.decisions(row)) {
                    val destructive = decision in setOf(ReportDecision.Delete,ReportDecision.Revoke)
                    ShareTextButton({
                        val description = when (decision) {
                            ReportDecision.Delete -> "Удалятся снимки, сообщения и сама заявка №$id."
                            ReportDecision.Serious -> row.text("seriousChangeReason")
                            else -> "№$id · $title"
                        }
                        ask(AdminOperation(decision.title + "?",description,destructive) { service.decide(id,decision) })
                    }) { Text(decision.title,color = if (destructive) Share.colors.danger else Share.colors.highlight) }
                }
            }
        }
    }
}

private fun JsonObject.time(key: String) = text(key).toLongOrNull()?.coerceAtLeast(0L) ?: 0L
private fun duration(ms: Long): String {
    val sec = ms/1000
    return if (sec < 60) "$sec с" else if (sec < 3600) "${sec/60} мин ${sec%60} с" else "${sec/3600} ч ${sec/60%60} мин"
}

@Composable
private fun ReportTiming(timing: JsonObject) {
    val phases = timing.records("phases")
    val total = timing.time("totalMs")
    if (phases.isEmpty() || total == 0L) { ShareHint("Пока нет замеров времени."); return }
    val colors = listOf(Share.colors.highlight,Color(0xff69b8ef),Color(0xff78cea9),Color(0xffffb160),Color(0xffd887ba))
    val labels = mapOf("analysis" to "Анализ","fix" to "Исправление","test" to "Тестирование",
        "build" to "Сборка","deploy" to "Раскатка")
    Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        ShareDonutChart(phases.mapIndexed { index,phase ->
            ShareSegment(phase.time("durationMs").toDouble(),colors[index%colors.size])
        },"Затраты времени по этапам",Modifier.size(86.dp),total.toDouble())
        Column(Modifier.weight(1f)) {
            Text("Работа · " + duration(total))
            phases.forEachIndexed { index,phase ->
                val key = phase.text("phase")
                Text((labels[key] ?: key) + " · " + duration(phase.time("durationMs")),color = colors[index%colors.size])
            }
        }
    }
    ShareHint("До начала работы · " + duration(timing.time("beforeWorkMs")))
    if (timing.yes("includesBuildInTest")) ShareHint("Для ранних замеров сборка включена в тестирование.")
}
