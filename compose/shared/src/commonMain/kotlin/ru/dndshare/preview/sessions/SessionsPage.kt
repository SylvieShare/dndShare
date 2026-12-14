package ru.dndshare.preview.sessions

import ru.dndshare.preview.*

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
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
    var replace by remember { mutableStateOf(false) }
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
                    try {
                        space.sessions.join(id, requireNotNull(selected))
                        nav.go("/sessions/$id")
                    } catch (problem: Problem) {
                        if (problem.status == 409) replace = true else throw problem
                    }
                }
            }, enabled = selected != null, busy = action.busy) { Text("Присоединиться") }
            if (replace) ShareDialog(
                onDismissRequest = { replace = false }, title = { ShareHeading("Сменить приключение?") },
                text = { Text("Если персонаж участвует в другом приключении, он покинет его и присоединится к выбранной сессии.") },
                confirmButton = { ShareButton({
                    action.run {
                        val id = info.text("uuid")
                        replace = false
                        space.sessions.join(id, requireNotNull(selected), replace = true)
                        nav.go("/sessions/$id")
                    }
                }, busy = action.busy) { Text("Перейти") } },
                dismissButton = { ShareTextButton({ replace = false }) { Text("Отмена") } },
            )
        }
    }
}

internal val worldTabs=mapOf(
    StoryKind.Location to "Локации",StoryKind.Npc to "NPC",StoryKind.Quest to "Задания",StoryKind.Material to "Материалы"
)
private val sessionModes=mapOf("story" to "Сюжет","journal" to "Дневник","maps" to "Карты","globalMaps" to "Мир",
    "events" to "Хроника","settings" to "Настройки","music" to "Музыка")

internal fun sessionTab(view:SessionView,path:String,mark:WorldBookmark):String {
    if (!view.master) return "Партия"
    return sessionModes[path.substringAfter("?view=","").substringBefore('&')] ?: worldTabs[mark.section] ?: "Сюжет"
}

@Composable
internal fun SessionPage(id: String, requested: Long?, music: @Composable (SessionView, Boolean, () -> Unit) -> Unit, maps: @Composable (SessionView, MapBook) -> Unit) {
    val nav = LocalNav.current
    val repo = LocalSpace.current.sessions
    val positions = LocalSpace.current.worldPositions
    val request = rememberRequest(repo,id) {
        val session = repo.get(id)
        session to if (session.master) positions.read(session) else WorldBookmark()
    }
    val stream = remember(repo, id) { repo.live(id) }
    val live by stream.collectAsState(LiveSession())
    LaunchedEffect(live.reload) { if (live.reload > 0) request.retry() }
    val action = rememberAction()
    Column(Modifier.fillMaxSize()) {
        Loaded(request) { (view,saved) ->
            val session = view.session
            val participants = live.participants ?: view.participants
            var mark by remember(id,view.myRole) { mutableStateOf(saved.atAddress(nav.current)) }
            var tab by rememberSaveable(id,view.myRole) { mutableStateOf(sessionTab(view,nav.current,mark)) }
            var applied by remember(id,view.myRole) { mutableStateOf(nav.current) }
            val guard=remember(id,view.myRole) { WorldGuard() }
            guard.Dialog()
            var battleOverWorld by remember(view.myRole) { mutableStateOf(false) }
            fun show(position:WorldBookmark) {
                mark=position
                tab=worldTabs[position.section] ?: "Сюжет"
                battleOverWorld=false
                nav.sessionView(id,position.query())
                applied=nav.current
            }
            fun switch(next:String) {
                val kind=worldTabs.entries.find { it.value==next }?.key
                if (kind!=null && view.master) {
                    show(if (mark.section==kind) mark else mark.select(kind))
                    return
                }
                battleOverWorld=next=="Бой" && tab in worldTabs.values && view.master
                if (battleOverWorld) return
                tab=next
                if (view.master) {
                    if (mark.section!=null) mark=mark.select(null)
                    val target=sessionModes.entries.firstOrNull { it.value==next }?.key
                    nav.sessionView(id,if (target==null || target=="story") "" else "?view=$target")
                    applied=nav.current
                }
            }
            fun select(next:String) {
                if (next=="Бой" || next==tab) switch(next) else guard.leave { switch(next) }
            }
            LaunchedEffect(nav.current,view.myRole) {
                if (view.master && nav.current!=applied) {
                    applied=nav.current
                    mark=if ('?' in applied) mark.atAddress(applied) else mark.select(null)
                    tab=sessionTab(view,applied,mark)
                    battleOverWorld=false
                }
            }
            LaunchedEffect(mark,view.myRole) {
                if (view.master) {
                    try { positions.save(view,mark) } catch (e:Exception) { e.explanation() }
                }
            }
            val canvas = remember(view.session.uuid,view.myRole) { StoryCanvasState() }
            val guide = rememberGuide(sessionProfile(view),sessionPages(view.master),!request.loading)
            // Manual replay may start over an unsaved graph layout. Leave its editor mounted.
            val temporaryTab = guide.page?.tab?.takeUnless { guide.manual }
            val label = (temporaryTab ?: tab).takeIf { view.master || it in setOf("Партия","Кубики","Хроника","Общение") } ?: "Партия"
            LaunchedEffect(label) { if (label!="Бой") canvas.combatSource=null }
            TableHeader(view, if (battleOverWorld) "Бой" else label, ::select, request::retry, guide::start) { guard.leave { nav.go("/sessions") } }
            if (live.reconnecting) {
                ShareHint("Восстанавливаем связь с сессией. Данные могут устареть.",
                    Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=6.dp))
            }
            if (view.master) music(view,label == "Музыка") { select("Музыка") }
            val kind=worldTabs.entries.find { it.value==label }?.key
            if (label != "Музыка") key(view.myRole, if (kind==null) label else "world") {
                if (view.master && kind!=null) {
                    Box(Modifier.fillMaxSize()) {
                        StoryWorkspace(view,participants,canvas,request::retry,::select) {
                            WorldPage(view,kind,mark,request.revision,guard,::show) { chapter,scene ->
                                canvas.chapter=chapter
                                canvas.arcId=chapter["arcId"].referenceId()
                                canvas.scene=scene
                                select("Сюжет")
                            }
                        }
                        if (battleOverWorld) Column(Modifier.fillMaxSize().background(Share.colors.background)) {
                            ShareTextButton({ battleOverWorld=false }) { Text("Вернуться · "+label) }
                            Page { BattleDesk(view,participants,null) }
                        }
                    }
                } else if (view.master && label == "Сюжет") {
                    StoryWorkspace(view,participants,canvas,request::retry,::select)
                } else if (view.master && label == "Дневник") {
                    SessionDiary(view,requested)
                } else if (view.master && label in setOf("Карты", "Мир")) {
                    maps(view, if (label == "Карты") MapBook.Table else MapBook.World)
                } else Page {
                    when (label) {
                        "Экран" -> DisplaySettings(view)
                        "Настройки" -> SessionPreferences(view, request::retry, guide::start)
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
                            PartyMembers(view, participants, request::retry)
                            if (!view.master) MeetingSchedule(view)
                        }
                        "Бой" -> BattleDesk(view, participants,canvas.combatSource)
                        "Хроника" -> if (live.connected || live.events.isNotEmpty()) {
                            ShareHeading("Хроника")
                            if (live.events.isEmpty()) ShareHint("Событий пока нет.")
                            for (event in live.events.asReversed()) {
                                ShareTile(Modifier.fillMaxWidth()) {
                                    Text(event.text("actorName").ifBlank { event.text("authorName") })
                                    ShareHint(event.text("action"))
                                    val data = event["data"].objectValue()
                                    if (data.label().isNotBlank()) Text(data.label())
                                    if (event.text("type") == "chat_message") Text(data.text("message"))
                                }
                            }
                        } else SessionHistory(id, repo)
                        "Кубики" -> Dice()
                        "Таймеры" -> Timers(id, repo)
                        "Общение", "Инвентарь" -> ExchangePage(view, participants, live)
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionHistory(id: String, repo: Sessions) {
    val data = rememberRequest(id) { repo.events(id) }
    Loaded(data) { doc ->
        val rows = doc["events"].arrayValue().filterIsInstance<JsonObject>()
        ShareHeading("Хроника · " + rows.size)
        for (row in rows) {
            ShareTile(Modifier.fillMaxWidth()) {
                Text(row.text("actorName").ifBlank { row.text("authorName") })
                ShareHint(row.text("action"))
                val details = row["data"].objectValue()
                if (details.text("message").isNotBlank()) Text(details.text("message"))
            }
        }
    }
}
