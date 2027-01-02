package ru.dndshare.preview.sessions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.model.text
import ru.dndshare.client.session.EncounterBoard
import ru.dndshare.preview.FormDialog
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal data class InitiativeFocus(val uid: String, val name: String, val value: String)

@Composable
internal fun InitiativeMark(desk: EncounterSession, board: EncounterBoard, row: JsonObject,
                            name: String, modifier: Modifier = Modifier) {
    val value = row.text("initiative")
    val label = value.ifBlank { "—" }
    val editable = desk.ready && row.text("position") != "dead"
    val target = if (editable) Modifier.clickable(role = Role.Button) {
        desk.state.initiativeFocus = InitiativeFocus(row.text("uid"), name, value)
    }.semantics { contentDescription = "Инициатива · $name · $label" } else Modifier
    Column(modifier, horizontalAlignment = Alignment.End) {
        Row(target.padding(horizontal = 4.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(painterResource(Res.drawable.lucide_zap), if (editable) null else "Инициатива", Modifier.size(13.dp),
                tint = Share.colors.highlight)
            Text(label, if (editable) Modifier.clearAndSetSemantics {} else Modifier,
                color = Share.colors.secondary, fontSize = 12.sp)
        }
        if (row["surprised"] == JsonPrimitive(true) && (!board.active || board.round == 0)) {
            Text("Врасплох", color = Share.colors.warning, fontSize = 10.sp, lineHeight = 12.sp)
        }
    }
}

@Composable
internal fun InitiativeActions(desk: EncounterSession, row: JsonObject, name: String, close: () -> Unit) {
    val board = desk.board ?: return
    val position = row.text("position")
    if (position == "dead") return
    val uid = row.text("uid")
    val open = shareMenuExitAction {
        close()
        desk.state.initiativeFocus = InitiativeFocus(uid, name, row.text("initiative"))
    }
    ShareActionItem("Инициатива", enabled = desk.ready, onClick = open,
        icon = { Icon(painterResource(Res.drawable.lucide_zap), null) },
        trailing = { ShareHint(row.text("initiative").ifBlank { "—" }) })
    if (!board.active) {
        ShareActionItem("Бросить инициативу", enabled = desk.ready,
            icon = { Icon(painterResource(Res.drawable.lucide_dices), null) },
            onClick = shareMenuExitAction {
                close()
                desk.withInitiative { roll ->
                    board.change(uid) { actor -> JsonObject(actor + ("initiative" to JsonPrimitive(roll(actor)))) }
                }
            })
    }
    if (position == "combat" && (!board.active || board.round == 0)) {
        val surprised = row["surprised"] == JsonPrimitive(true)
        ShareActionItem(if (surprised) "Убрать «врасплох»" else "Застигнут врасплох",
            enabled = desk.ready, selected = surprised,
            icon = { Icon(painterResource(Res.drawable.lucide_activity), null) },
            onClick = shareMenuExitAction {
                close()
                desk.apply(board.change(uid) { JsonObject(it + ("surprised" to JsonPrimitive(!surprised))) })
            })
    }
}

@Composable
internal fun InitiativeEditor(desk: EncounterSession, focus: InitiativeFocus) {
    val board = desk.board ?: return
    val row = board.rows.singleOrNull { it.text("uid") == focus.uid && it.text("position") != "dead" }
    val close = { desk.state.initiativeFocus = null }
    if (row == null) {
        LaunchedEffect(focus.uid) { close() }
        return
    }

    val current = row.text("initiative")
    var before by rememberSaveable(focus.uid) { mutableStateOf(focus.value) }
    var input by rememberSaveable(focus.uid) { mutableStateOf(focus.value) }
    val number = input.toIntOrNull()
    val valid = input.isEmpty() || number != null
    val changed = if (input.isEmpty()) before.isNotEmpty() else number != before.toIntOrNull()
    val stale = current != before
    FormDialog(close, title = { ShareHeading("Инициатива · " + focus.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ShareEditorInput(input, { input = it }, "Значение инициативы", Modifier.fillMaxWidth(),
                    placeholder = "—", signLabel = "Сменить знак инициативы", allowEmpty = true)
                if (!valid) ShareHint("Введите целое число.")
                if (input.isNotEmpty()) ShareTextButton({ input = "" }) { Text("Очистить") }
                if (stale) {
                    ShareHint("Инициатива изменилась в другом окне · " + current.ifBlank { "—" })
                    ShareTextButton({ before = current; input = current }) { Text("Загрузить значение") }
                }
            }
        },
        confirmButton = {
            ShareButton({
                val value = number?.let(::JsonPrimitive) ?: JsonNull
                desk.apply(board.change(focus.uid) { JsonObject(it + ("initiative" to value)) })
                close()
            }, enabled = desk.ready && valid && changed && !stale) { Text("Сохранить") }
        },
        dismissButton = { ShareTextButton(close) { Text("Отмена") } })
}
