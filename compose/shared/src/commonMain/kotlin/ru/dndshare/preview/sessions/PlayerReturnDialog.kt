package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun PlayerReturnDialog(desk: EncounterSession, row: JsonObject, member: JsonObject, close: () -> Unit) {
    val original = remember { member }
    val before = remember { row }
    val version = remember { desk.request.value?.version }
    val stale = original != member || before != row || version != desk.request.value?.version
    val health = rememberRequest(original) { desk.revivalHealth(original) }
    val hp = health.value
    val stage = row["defeatedOnScene"] == JsonPrimitive(true)
    var input by remember { mutableStateOf("1") }
    val amount = if (hp != null && hp.current > 0) 0 else input.toIntOrNull()
    val valid = desk.ready && !stale && hp != null && amount != null &&
        (hp.current > 0 || amount in 1..hp.maximum)
    ShareDialog(onDismissRequest = close, title = { ShareHeading(member.participantName()) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (stale) ShareHint("Лист или бой изменился. Откройте окно заново.")
                else Loaded(health) { pools ->
                    ShareHint(if (stage) "Персонаж вернётся на сцену со своей инициативой. Текущий ход сохранится."
                        else "Персонаж вернётся в запас.")
                    if (pools.current > 0) {
                        EncounterPools(pools,false,null)
                        ShareHint("Хиты уже восстановлены и не изменятся.")
                    } else {
                        ShareLabeledField(input, { input = it.filter(Char::isDigit).take(7) }, "Хиты после возвращения",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        ShareHint("От 1 до " + pools.maximum + ". " + if (member.text("templateName") == "CYBERPUNK_RED")
                            "Штраф проверок смерти сбросится. Травмы сохранятся."
                            else "Спасброски от смерти сбросятся. Временные хиты сохранятся.")
                    }
                }
            }
        },
        confirmButton = { ShareButton({
            if (valid) {
                desk.revive(member,row.text("uid"),requireNotNull(amount))
                close()
            }
        },enabled = valid) { Text(if (stage) "На сцену" else "В запас") } },
        dismissButton = { ShareTextButton(close) { Text("Отмена") } })
}
