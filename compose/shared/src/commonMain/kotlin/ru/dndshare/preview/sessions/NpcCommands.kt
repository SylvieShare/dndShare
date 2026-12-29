package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.referenceId
import ru.dndshare.client.character.objectValue
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal enum class NpcOperation { Configure, Copy, Delete, Details }
internal data class NpcCommand(val op: NpcOperation, val rows: List<JsonObject>)

@Composable
internal fun NpcMark(row: JsonObject) {
    TargetMarker(row.text("markerLetter"),row.text("iconColor"),stripe=true)
}

@Composable
internal fun NpcCommands(desk: EncounterSession, row: JsonObject, close: () -> Unit) {
    val nav = LocalNav.current
    fun open(operation: NpcOperation) {
        desk.state.edit = NpcCommand(operation, listOf(row))
        close()
    }
    val fields=row["override"].objectValue()
    if (row["itemId"].referenceId()==null && (fields.text("description").isNotBlank() || fields["redStats"] is JsonObject))
        ShareActionItem("Открыть карточку", icon = { Icon(painterResource(Res.drawable.lucide_book_open), null) }) {
            open(NpcOperation.Details)
        }
    row["itemId"].referenceId()?.let { id ->
        ShareActionItem("Открыть карточку", icon = { Icon(painterResource(Res.drawable.lucide_book_open), null) }) {
            close()
            nav.go(itemAddress(id, desk.view.session.sourceVersionId))
        }
    }
    ShareActionItem("История урона и эффектов", icon = { Icon(painterResource(Res.drawable.lucide_clock_3), null) }) {
        desk.state.historyUid = row.text("uid")
        close()
    }
    ShareActionItem("Метка, сторона и заметка", enabled = desk.ready,
        icon = { Icon(painterResource(Res.drawable.lucide_palette), null) }) { open(NpcOperation.Configure) }
    ShareActionItem("Создать копии", enabled = desk.ready,
        icon = { Icon(painterResource(Res.drawable.lucide_copy), null) }) { open(NpcOperation.Copy) }
    if (desk.view.session.systemName != "Cyberpunk") ShareActionItem("Состояния", enabled = desk.ready,
        icon = { Icon(painterResource(Res.drawable.lucide_activity), null) }) {
        desk.state.conditionTarget = row
        close()
    }
    ShareActionItem("Удалить существо", enabled = desk.ready, danger = true,
        icon = { Icon(painterResource(Res.drawable.lucide_trash), null) }) { open(NpcOperation.Delete) }
}

@Composable
internal fun NpcCommandDialog(desk: EncounterSession, command: NpcCommand) {
    val board = desk.board ?: return
    val original = command.rows.first()
    val uid = original.text("uid")
    if (command.op==NpcOperation.Details) {
        val current=board.rows.singleOrNull { it.text("uid")==uid && it.text("type")=="npc" }
        if (desk.view.master && current!=null) ManualNpcDetails(current) { desk.state.edit=null }
        else LaunchedEffect(command) { desk.state.edit=null }
        return
    }
    val ids = command.rows.mapTo(mutableSetOf()) { it.text("uid") }
    val stale = board.rows.filter { it.text("uid") in ids } != command.rows
    val delete = command.op == NpcOperation.Delete
    val copying = command.op == NpcOperation.Copy
    var count by remember { mutableIntStateOf(1) }
    var note by remember { mutableStateOf(original.text("note")) }
    var color by remember { mutableStateOf(original.text("iconColor")) }
    var side by remember { mutableStateOf(original.text("side")) }
    var letter by remember { mutableStateOf(original.text("markerLetter")) }
    val close = { desk.state.edit = null }
    val valid = when {
        delete -> true
        copying -> board.rows.size + count <= 2000
        else -> (side.isBlank() || side in npcSides) && (letter.isBlank() || letter.singleOrNull()?.let { it in 'A'..'Z' } == true) &&
            (color != original.text("iconColor") || note != original.text("note") ||
                side != original.text("side") || letter != original.text("markerLetter"))
    }
    FormDialog(onDismissRequest = close, scrollable = true, title = {
        ShareHeading(if (delete) "Удалить существ?" else if (copying) "Копии в запасе" else "Параметры существа")
    }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (stale) ShareHint("Состав изменился. Откройте действие заново.")
            when (command.op) {
                NpcOperation.Details -> Unit
                NpcOperation.Delete -> Text("Из сессии будет удалено существ · ${ids.size}. Отменить удаление нельзя.")
                NpcOperation.Copy -> {
                    Counter("Количество", count, 1..20) { count = it }
                    if (!valid) ShareHint("В бою может быть не более 2000 участников.")
                }
                NpcOperation.Configure -> {
                    ChooseRow("Сторона", listOf("" to "По умолчанию") + npcSides.toList(), listOf(side)) { side = it }
                    ChooseRow("Буква", ('A'..'Z').map { it.toString() to it.toString() }, listOf(letter)) { letter = it }
                    if (letter.isNotEmpty() && board.rows.any { it.text("uid") != uid && it.text("markerLetter") == letter })
                        ShareHint("Буква занята. При сохранении существа обменяются метками.")
                    ShareHint("Цвет метки")
                    Tint(color) { color = if (it == color) "" else it }
                    if (color.isNotEmpty()) ShareTextButton({ color = "" }) { Text("Убрать цвет") }
                    ShareField(note, { note = it }, Modifier.fillMaxWidth(), minLines = 2, label = { Text("Заметка") })
                }
            }
        }
    }, confirmButton = {
        ShareButton({
            val next = when (command.op) {
                NpcOperation.Details -> return@ShareButton
                NpcOperation.Delete -> board.removeNpcs(ids)
                NpcOperation.Copy -> board.copyNpc(uid, count)
                NpcOperation.Configure -> board.configureNpc(uid, note, side, color, letter)
            }
            desk.apply(next)
            close()
        }, enabled = desk.ready && valid && !stale, destructive = delete) {
            Text(if (delete) "Удалить" else if (copying) "Создать ×$count" else "Сохранить")
        }
    }, dismissButton = { ShareTextButton(close) { Text("Отмена") } })
}
