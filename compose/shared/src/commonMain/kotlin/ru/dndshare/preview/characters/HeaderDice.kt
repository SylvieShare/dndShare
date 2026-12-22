package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.rollDice
import ru.dndshare.resources.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun HeaderDice(rolls: RollPanelState, close: () -> Unit) {
    val notices = LocalNotices.current
    var expression by remember { mutableStateOf("1d20") }
    var invalid by remember { mutableStateOf(false) }
    fun roll(formula: String) {
        val value = runCatching { rollDice(formula.lowercase().replace('к', 'd')) }.getOrNull()
        invalid = value == null
        if (value != null) {
            notices.post(AppNotice("Бросок · $formula", "", value.total.toString(), body = { RolledDice(value.parts) }))
            close()
        }
    }
    ShareActionMenu(close, anchor = ShareMenuAnchor.Pointer, width = 338.dp,
        header = {
            Row(Modifier.fillMaxWidth().padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                ShareHeading("Кубики", Modifier.weight(1f))
                ShareIconButton(shareMenuExitAction(close)) {
                    Icon(painterResource(Res.drawable.lucide_x), "Закрыть", Modifier.size(18.dp))
                }
            }
        }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (group in listOf(listOf(4,6,8,10), listOf(12,20,100))) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    group.forEach { sides ->
                        val label = "d$sides"
                        ShareTile(Modifier.weight(1f), onClick = { roll(label) },
                            color = Share.colors.raised,
                            padding = PaddingValues(0.dp)) {
                            Row(Modifier.fillMaxWidth().height(50.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center) {
                                SystemDie(sides, 42.dp)
                            }
                        }
                    }
                }
            }
            ShareMenuDivider()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShareField(expression, { expression = it.take(80); invalid = false }, Modifier.weight(1f),
                    singleLine = true, label = { Text("Формула") })
                ShareButton({ roll(expression) }, enabled = expression.isNotBlank()) { Text("Бросить") }
            }
            if (invalid) ShareHint("Проверьте формулу броска")
            rolls.result?.let { last ->
                ShareActionItem("Последний бросок · " + last.roll.title, onClick = shareMenuExitAction {
                    close()
                    rolls.details = last
                })
            }

        }
    }
}
