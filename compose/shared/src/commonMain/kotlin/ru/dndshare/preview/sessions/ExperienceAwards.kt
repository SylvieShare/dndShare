package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal fun EncounterSession.recipients(ids: Set<String>): List<JsonObject> {
    val red = view.session.systemName == "Cyberpunk"
    return participants.filter { player ->
        player.text("charUuid") in ids && player["canOpenSheet"] == JsonPrimitive(true) &&
            player.experiencePoints(red) != null
    }
}

@Composable
internal fun ExperienceDialog(desk: EncounterSession, ids: Set<String>) {
    val close = { desk.state.experienceTargets = null }
    val red = desk.view.session.systemName == "Cyberpunk"
    val actors = desk.recipients(ids)
    val live = desk.board?.rows.orEmpty().filter { it.text("position") != "dead" }.map { it.text("charUuid") }
    val valid = actors.size == ids.size && live.containsAll(ids)
    val max = experienceLimit(red) - (actors.maxOfOrNull { it.experiencePoints(red) ?: 0 } ?: 0)
    val pending = desk.experienceQueue.value?.isEmpty() != true
    FormDialog(onDismissRequest = close, scrollable = true,
        title = { ShareHeading(if (red) "Добавить IP" else "Добавить опыт") },
        confirmButton = { ShareTextButton(close) { Text("Отмена") } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!valid) ShareHint("Состав изменился. Выберите персонажей заново.")
                if (pending) ShareHint("Сначала завершите предыдущее начисление.")
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 162.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(actors, key = { it.text("charUuid") }) { player ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Artwork(player.participantImage(), player.participantName(), Modifier.size(40.dp), character = true)
                            Text(player.participantName(), Modifier.weight(1f))
                            ShareHint(player.experiencePoints(red).toString())
                        }
                    }
                }
                SheetCalculator(desk.ready && valid && !pending && max > 0, max.coerceAtLeast(1).toLong()) { value, _ ->
                    CalculatorAction("Начислить каждому", Share.colors.highlight, value?.let { "+$it × ${actors.size}" },
                        value != null && value > 0) {
                        desk.award(ids, requireNotNull(value).toInt())
                        close()
                    }
                }
            }
        })
}

@Composable
internal fun ExperienceFeedback(desk: EncounterSession) {
    val queue = desk.experienceQueue
    if (queue.failure != null) ShareTextButton(queue::retry) { Text("Проверить начисления") }
    desk.state.experienceResult?.let { result ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(result, Modifier.weight(1f), color = Share.colors.success)
            ShareIconButton({ desk.state.experienceResult = null }) {
                Icon(painterResource(Res.drawable.lucide_x), "Закрыть")
            }
        }
    }
    val batch = queue.value?.singleOrNull() ?: return
    var stop by remember(batch.id) { mutableStateOf(false) }
    val names = desk.participants.associate { it.text("charUuid") to it.participantName() }
    ShareHint("Начисление по ${batch.amount} · подтверждено ${batch.total - batch.remaining.size} из ${batch.total}")
    ShareHint("Остались · " + batch.remaining.joinToString(limit = 4) { names[it.actor] ?: "Недоступный персонаж" })
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ShareSecondaryButton({ desk.retryAward(batch) }, enabled = desk.ready) { Text("Повторить для оставшихся") }
        ShareTextButton({ stop = true }, enabled = desk.ready) { Text("Завершить") }
    }
    if (stop) ShareDialog(onDismissRequest = { stop = false },
        text = { Text("Прекратить повторы? Уже начисленные очки сохранятся. Проверьте неподтверждённые листы перед новым начислением.") },
        confirmButton = { ShareButton({ stop = false; desk.stopAward(batch) }, destructive = true) { Text("Завершить") } },
        dismissButton = { ShareTextButton({ stop = false }) { Text("Отмена") } })
}
