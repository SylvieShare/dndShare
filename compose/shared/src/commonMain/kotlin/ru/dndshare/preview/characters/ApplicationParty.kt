package ru.dndshare.preview.characters

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal class ApplicationParty(
    val memberships: Request<List<CharacterSession>>,
    val selected: CharacterSession?,
    val roster: Request<List<SessionView>>,
    val missing: Boolean,
    val choose: (String) -> Unit,
    val personal: () -> Unit,
) {
    val view get() = roster.value?.singleOrNull()?.takeIf { !roster.loading && roster.failure == null }
}

@Composable
internal fun rememberApplicationParty(editor: SheetEditor, needRoster: Boolean = true): ApplicationParty {
    val space = LocalSpace.current
    val id = editor.id
    val rooms = rememberRequest(space, id) { space.characters.sessions(id).filterNot { it.isGm } }
    // Pin the destination for this dialog, even if a refresh replaces the roster.
    var selected by remember(space, id, editor.rolls) { mutableStateOf(editor.rolls.chosen ?: editor.eventSession) }
    val room = rooms.value.orEmpty().selectedSession(selected)
    if (selected == null && room != null) SideEffect { selected = room.uuid }
    val missing = selected != null && room == null && !rooms.loading && rooms.failure == null
    val roster = rememberRequest(space, id, room?.uuid, needRoster) {
        if (room == null || !needRoster) emptyList() else {
            val view = space.sessions.get(room.uuid)
            if (view.master || view.myCharUuid != id || view.session.uuid != room.uuid)
                throw Problem(403, "Участие в этой сессии изменилось.")
            listOf(view)
        }
    }
    return ApplicationParty(rooms, room, roster, missing, { selected = it }, { selected = null })
}

@Composable
internal fun ApplicationSessionChoice(party: ApplicationParty, busy: Boolean) {
    val rooms = party.memberships.value.orEmpty()
    if (party.missing) ShareHint("Предыдущая сессия недоступна.")
    if (!busy && (rooms.size > 1 || party.missing)) {
        if (rooms.isEmpty()) ShareTextButton(party.personal) { Text("Продолжить без сессии") }
        else ChooseRow("Сессия", rooms.map { it.uuid to it.name }, listOfNotNull(party.selected?.uuid), party.choose)
    }
    if (party.memberships.failure != null || party.roster.failure != null) {
        ShareTextButton({ party.memberships.retry(); party.roster.retry() }, enabled = !busy) {
            Text("Обновить список участников")
        }
    }
}
