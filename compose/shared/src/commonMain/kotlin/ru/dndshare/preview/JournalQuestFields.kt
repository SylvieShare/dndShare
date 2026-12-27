package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.data.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun QuestProgress(quest: JournalQuest, enabled: Boolean, update: (JournalQuest) -> Unit) {
    if (quest.goals.isNotEmpty()) Kicker("Выполнено · ${quest.completed} / ${quest.goals.size}")
    for (goal in quest.goals) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ShareCheckbox(goal.done, { update(quest.replace(goal.copy(done = it))) }, enabled = enabled)
            Text(goal.text, Modifier.weight(1f), color = if (goal.done) Share.colors.muted else Share.colors.text,
                textDecoration = if (goal.done) TextDecoration.LineThrough else null)
        }
    }
    if (quest.reward.isNotBlank()) {
        Kicker("Награда")
        Text(quest.reward, color = Share.colors.highlight)
    }
}

@Composable
internal fun QuestFields(quest: JournalQuest, enabled: Boolean, update: (JournalQuest) -> Unit) {
    Kicker("Цели задания")
    for ((index, goal) in quest.goals.withIndex()) key(goal.id) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ShareCheckbox(goal.done, { update(quest.replace(goal.copy(done = it))) }, enabled = enabled)
            ShareLabeledField(goal.text, { update(quest.replace(goal.copy(text = it.take(500)))) },
                "Пункт ${index + 1}", Modifier.weight(1f), enabled = enabled)
            ShareIconButton({ update(quest.remove(goal)) }, enabled = enabled) {
                Icon(painterResource(Res.drawable.lucide_trash), "Удалить пункт ${index + 1}", tint = Share.colors.danger)
            }
        }
    }
    ShareSecondaryButton({ update(quest.append()) }, enabled = enabled && quest.goals.size < 100) { Text("+ Добавить пункт") }
    ShareLabeledField(quest.reward, { update(quest.copy(reward = it.take(2000))) }, "Награда", enabled = enabled)
}
