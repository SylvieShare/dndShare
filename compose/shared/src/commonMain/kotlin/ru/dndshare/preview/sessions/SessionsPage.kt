package ru.dndshare.preview.sessions

import ru.dndshare.preview.*

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.sylvieshare.ui.*

private val statuses = mapOf("active" to "Идёт", "stopped" to "Приостановлена", "completed" to "Завершена")

@Composable
internal fun SessionList() {
    val space = LocalSpace.current
    val repo = space.sessions
    val nav = LocalNav.current
    val edition = LocalEdition.current
    val action = rememberAction()
    val sessions = rememberRequest(space) { repo.list() }
    var creating by remember { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var invite by rememberSaveable { mutableStateOf("") }
    Page {
        if (creating) {
            ShareHeading("Новая сессия")
            ShareValueRow("Редакция", edition?.caption() ?: "Выбрать", onClick = { nav.picker = true })
            ShareField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Название") })
            ShareField(description, { description = it }, Modifier.fillMaxWidth(), minLines = 3, label = { Text("Описание") })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShareSecondaryButton({ creating = false }) { Text("Отмена") }
                ShareButton({
                    action.run {
                        val id = repo.create(name, description, requireNotNull(edition))
                        nav.go("/sessions/$id")
                    }
                }, enabled = name.isNotBlank() && edition != null, busy = action.busy) { Text("Создать") }
            }
        } else {
            ShareButton({ creating = true }) { Text("Создать сессию") }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShareField(invite, { invite = it.trim().take(80) }, Modifier.weight(1f), singleLine = true,
                    label = { Text("Код приглашения") })
                val code = invite.substringAfterLast('/')
                ShareSecondaryButton({ nav.go("/join/$code") }, enabled = code.matches(Regex("[a-zA-Z0-9_-]+"))) { Text("Войти") }
            }
        }
        Feedback(action)
        Loaded(sessions) { list ->
            if (list.isEmpty()) ShareHint("Здесь появятся созданные сессии и партии, в которых вы участвуете.")
            for ((gm, entries) in list.groupBy { it.master }) {
                ShareHeading(if (gm) "Я веду" else "Я играю")
                for (entry in entries) {
                    val session = entry.session
                    ShareTile(Modifier.fillMaxWidth(), onClick = { nav.go("/sessions/" + session.uuid) }) {
                        Kicker(statuses[session.status].orEmpty() + " · ${entry.participants.size} участников")
                        Display(session.name, 26f)
                        ShareHint(listOfNotNull(session.systemName, session.rulesVersion, entry.currentChapter?.label()).joinToString(" · "))
                    }
                }
            }
        }
    }
}

@Composable
internal fun JoinPage(code: String) {
    val space = LocalSpace.current
    val nav = LocalNav.current
    val action = rememberAction()
    val invitation = rememberRequest(code) { space.sessions.byCode(code) to space.characters.list() }
    var selected by remember { mutableStateOf<Long?>(null) }
    Page {
        Loaded(invitation) { (info, list) ->
            Display(info.label(), 32f)
            ShareHint(info.text("description"))
            val edition = info.text("sourceVersionId").toLongOrNull()
            val eligible = list.chars.filter { edition == null || it.sourceVersionId == edition }
            if (eligible.isEmpty()) ShareHint("Для этой сессии нет подходящего персонажа.")
            for (hero in eligible) ShareTile(Modifier.fillMaxWidth(), selected = hero.id == selected,
                onClick = { selected = hero.id }) { Text(hero.name) }
            Feedback(action)
            ShareButton({
                action.run {
                    val id = info.text("uuid")
                    space.sessions.join(id, requireNotNull(selected))
                    nav.go("/sessions/$id")
                }
            }, enabled = selected != null, busy = action.busy) { Text("Присоединиться") }
        }
    }
}

@Composable
internal fun SessionPage(id: String) {
    val nav = LocalNav.current
    val repo = LocalSpace.current.sessions
    val request = rememberRequest(id) { repo.get(id) }
    val stream = remember(repo, id) { repo.live(id) }
    val live by stream.collectAsState(LiveSession())
    LaunchedEffect(live.reload) { if (live.reload > 0) request.retry() }
    val action = rememberAction()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Loaded(request) { view ->
            val session = view.session
            val participants = live.participants ?: view.participants
            val tabs = listOf("Партия", "Хроника", "Кубики") +
                if (view.master) listOf("Сюжет", "Мир", "Бой", "Материалы", "Инвентарь", "Таймеры") else emptyList()
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(session.name, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                ShareTextButton(request::retry) { Text("Обновить") }
            }
            ScrollTabs(tabs, tab) { tab = it }
            key(tab) {
                Page {
                    when (val label = tabs.getOrNull(tab)) {
                        "Партия" -> {
                            if (view.master) {
                                ShareHint("Приглашение · " + session.inviteCode)
                                live.screens?.let { ShareHint("Подключено экранов · $it") }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ShareTextButton({ nav.go("/screen/" + session.displayCode) }) { Text("Экран игроков") }
                                    ShareTextButton({ nav.go("/map-screen/" + session.displayCode) }) { Text("Карта") }
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    statuses.forEach { (value, title) ->
                                        ShareChip(session.status == value, {
                                            action.run { repo.status(id, value); request.retry() }
                                        }, enabled = !action.busy) { Text(title) }
                                    }
                                }
                            } else ShareHint(statuses[session.status].orEmpty())
                            Feedback(action)
                            session.description?.let { Text(plain(it)) }
                            view.currentChapter?.let { chapter ->
                                ShareTile(Modifier.fillMaxWidth()) {
                                    Kicker(chapter.text("arcName"))
                                    ShareHeading(chapter.label())
                                    ShareHint(plain(chapter.text("description")))
                                }
                            }
                            ShareHeading("Участники · " + participants.size)
                            for (player in participants) {
                                val values = player["data"].objectValue()["values"].objectValue()
                                val name = values.text("name").ifBlank { values.text("char_name") }
                                    .ifBlank { values["identity"].objectValue().text("handle") }.ifBlank { "Персонаж" }
                                val canOpen = player["canOpenSheet"] == JsonPrimitive(true)
                                ShareValueRow(name, player.text("role"), filled = true,
                                    onClick = if (!canOpen) null else ({ nav.go("/char/" + player.text("charUuid")) }))
                            }
                        }
                        "Хроника" -> if (live.connected) {
                            ShareHeading("Хроника")
                            if (live.events.isEmpty()) ShareHint("Событий пока нет.")
                            for (event in live.events.asReversed()) {
                                ShareTile(Modifier.fillMaxWidth()) {
                                    Text(event.text("actorName").ifBlank { event.text("authorName") })
                                    ShareHint(event.text("action"))
                                    val data = event["data"].objectValue()
                                    if (data.label().isNotBlank()) Text(data.label())
                                }
                            }
                        } else SessionSection(id, label, repo, request::retry)
                        "Кубики" -> Dice()
                        "Таймеры" -> Timers(id, repo)
                        null -> ShareHint("Недоступно")
                        else -> key(if (label == "Инвентарь") live.inventory else 0L) {
                            SessionSection(id, label, repo, request::retry)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionSection(id: String, tab: String, repo: Sessions, refresh: () -> Unit) {
    val data = rememberRequest(tab) {
        when (tab) {
            "Сюжет" -> repo.chapters(id)
            "Мир" -> repo.world(id)
            "Материалы" -> repo.materials(id)
            "Инвентарь" -> repo.inventory(id)
            "Бой" -> repo.encounter(id)
            else -> repo.events(id)
        }
    }
    val action = rememberAction()
    Loaded(data) { doc ->
        val sections = when (tab) {
            "Сюжет" -> mapOf("chapters" to "Главы")
            "Мир" -> mapOf("locations" to "Локации", "npcs" to "Персонажи мастера", "quests" to "Задания", "scenes" to "Сцены")
            "Материалы" -> mapOf("materials" to tab)
            "Инвентарь" -> mapOf("entries" to tab)
            "Бой" -> emptyMap()
            else -> mapOf("events" to tab)
        }
        if (tab == "Бой") Encounter(doc["data"].objectValue())
        Feedback(action)
        for ((key, title) in sections) {
            val rows = doc[key].arrayValue()
            ShareHeading("$title · ${rows.size}")
            for (row in rows.map { it.objectValue() }) {
                val name = row.label().ifBlank { row.text("actorName").ifBlank { row.text("authorName") } }
                val desc = row.text("description").ifBlank { row.text("content") }.ifBlank { row.text("action") }
                ShareTile(Modifier.fillMaxWidth()) {
                    Text(name.ifBlank { row.text("type") })
                    if (desc.isNotEmpty()) ShareHint(plain(desc))
                    if (key == "chapters") ShareTextButton({
                        action.run { repo.selectChapter(id, row.text("id").toLong()); refresh() }
                    }, enabled = !action.busy) { Text("Сделать текущей") }
                }
            }
        }
    }
}

@Composable
internal fun PlayerDisplay(code: String) {
    val repo = LocalSpace.current.sessions
    val request = rememberRequest(code) { repo.display(code) }
    LaunchedEffect(code) { while (true) { delay(5000); if (!request.loading) request.retry() } }
    Page { Loaded(request) { Encounter(it) } }
}

@Composable
private fun Encounter(data: JsonObject) {
    ShareHeading(data.text("sessionName").ifBlank { "Бой" })
    if (data["active"] != JsonPrimitive(true)) ShareHint("Бой пока не начался.")
    else ShareHint("Раунд " + data.text("round"))
    data["combatants"].arrayValue().forEachIndexed { index, raw ->
        val row = raw.objectValue()
        val active = data["currentUid"] == row["uid"] && row["uid"] != null || index == data["turnIndex"].number(-1)
        ShareTile(Modifier.fillMaxWidth(), selected = active) { ShareValueRow(row.label(), row.text("initiative")) }
    }
}
