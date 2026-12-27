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
    val choose: (String) -> Unit,
) {
    val view get() = roster.value?.singleOrNull()?.takeIf { !roster.loading && roster.failure == null }
    val missing get() = selected == null && !memberships.value.isNullOrEmpty()
}

@Composable
internal fun rememberApplicationParty(editor: SheetEditor, needRoster: Boolean = true): ApplicationParty {
    val space = LocalSpace.current
    val id = editor.id
    val rooms = rememberRequest(space, id) { space.characters.sessions(id).filterNot { it.isGm } }
    var selected by remember(space, id) { mutableStateOf(editor.rolls.chosen) }
    val room = if (selected == null) rooms.value?.firstOrNull() else rooms.value?.find { it.uuid == selected }
    val roster = rememberRequest(space, id, room?.uuid, needRoster) {
        if (room == null || !needRoster) emptyList() else {
            val view = space.sessions.get(room.uuid)
            if (view.master || view.myCharUuid != id || view.session.uuid != room.uuid)
                throw Problem(403, "Участие в этой сессии изменилось.")
            listOf(view)
        }
    }
    return ApplicationParty(rooms, room, roster) { selected = it }
}

@Composable
internal fun ApplicationSessionChoice(party: ApplicationParty, busy: Boolean) {
    val rooms = party.memberships.value.orEmpty()
    if (rooms.size > 1 || party.missing) {
        ChooseRow("Сессия", rooms.map { it.uuid to it.name }, listOfNotNull(party.selected?.uuid), party.choose)
    }
    if (party.missing) ShareHint("Предыдущая сессия недоступна. Выберите другую.")
    if (party.memberships.failure != null || party.roster.failure != null) {
        ShareTextButton({ party.memberships.retry(); party.roster.retry() }, enabled = !busy) {
            Text("Обновить список участников")
        }
    }
}
