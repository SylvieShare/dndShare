package ru.dndshare.preview.sessions

import ru.dndshare.preview.*

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.clearAndSetSemantics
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
    DisposableEffect(nav) { onDispose { nav.creatingSession = false } }
    var name by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var invite by rememberSaveable { mutableStateOf("") }
    Page {
        if (nav.creatingSession) {
            fun dismiss() { if (!action.busy) nav.creatingSession = false }
            FormDialog(onDismissRequest = ::dismiss, scrollable = true,
                title = { ShareHeading("Новая сессия") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        ShareValueRow("Редакция", edition?.caption() ?: "Выбрать", onClick = { nav.picker = true })
                        ShareLabeledField(name, { name = it }, "Название", Modifier.fillMaxWidth())
                        ShareField(description, { description = it }, Modifier.fillMaxWidth(), minLines = 3,
                            label = { Text("Описание") })
                        Feedback(action)
                    }
                }, dismissButton = { ShareTextButton(::dismiss, enabled = !action.busy) { Text("Отмена") } },
                confirmButton = {
                    ShareButton({
                        action.run {
                            val id = repo.create(name, description, requireNotNull(edition))
                            nav.go("/sessions/$id")
                        }
                    }, enabled = name.isNotBlank() && edition != null, busy = action.busy) { Text("Создать") }
                })
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ShareField(invite, { invite = it.trim().take(1025) }, Modifier.weight(1f), singleLine = true,
                    label = { Text("Код или ссылка") })
            val code = invitationCode(invite)
            ShareSecondaryButton({ nav.go("/join/$code") }, enabled = code != null) { Text("Войти") }
        }
        if (!nav.creatingSession) Feedback(action)
        Loaded(sessions) { list ->
            if (list.isEmpty()) ShareHint("Здесь появятся созданные сессии и партии, в которых вы участвуете.")
            val groups = list.groupBy { it.master }
            for ((gm, entries) in groups) {
                if (groups.size > 1) ShareHeading(if (gm) "Я веду" else "Я играю")
                for (entry in entries) {
                    val session = entry.session
                    SessionCard(entry) { nav.go("/sessions/" + session.uuid) }
                }
            }
        }
    }
}

@Composable
private fun SessionCard(entry: SessionView, open: () -> Unit) {
    val session = entry.session
    val wide = LocalWindow.current != ShareWindow.Phone
    val chapter = entry.currentChapter
    val title = listOfNotNull(chapter?.text("arcName"), chapter?.label()).filter(String::isNotBlank).joinToString(" · ")
    val cover: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier.background(Brush.linearGradient(listOf(Share.colors.selection, Share.colors.header)))) {
            Text(session.name.take(1).uppercase(), Modifier.align(Alignment.Center), fontSize = 84.sp,
                fontWeight = FontWeight.Bold, color = Share.colors.highlight.copy(alpha = .14f))
            if (title.isNotEmpty()) Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                Kicker("Текущая глава", 10)
                Display(title, 19f)
            }
        }
    }
    val info: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(statuses[session.status].orEmpty().uppercase(), Modifier.background(Share.colors.selection,
                    MaterialTheme.shapes.small).padding(horizontal = 8.dp, vertical = 4.dp),
                    fontSize = 11.sp, color = Share.colors.highlight, fontWeight = FontWeight.Bold)
                ShareHint(listOfNotNull(session.systemName, session.rulesVersion).joinToString(" · "))
            }
            Display(session.name, 26f)
            ShareHint(session.description.orEmpty().ifBlank { "Без описания" })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                ShareHint("Игроков · " + entry.participants.size)
                Text("Открыть сессию  ›", color = Share.colors.highlight, fontSize = 13.sp)
            }
        }
    }
    ShareTile(Modifier.fillMaxWidth(), onClick = open, padding = PaddingValues(0.dp), gap = 0.dp) {
        if (wide) Row(Modifier.height(IntrinsicSize.Min)) {
            cover(Modifier.weight(.36f).fillMaxHeight())
            info(Modifier.weight(.64f))
        } else {
            cover(Modifier.fillMaxWidth().heightIn(min = 130.dp))
            info(Modifier.fillMaxWidth())
        }
    }
}

internal val worldTabs=mapOf(
    StoryKind.Location to "Локации",StoryKind.Npc to "NPC",StoryKind.Quest to "Задания",StoryKind.Material to "Материалы"
)
private val sessionModes=mapOf("story" to "Сюжет","journal" to "Дневник","maps" to "Карты","globalMaps" to "Мир",
    "events" to "Хроника","settings" to "Настройки","music" to "Музыка","combat" to "Бой")

private val playerTabs=setOf("Партия","Кубики","Хроника","Общение")

/** The navigation stack saves one screen per session. A link to an explicit
 * view always takes priority over an old tab restored for that same screen. */
internal fun sessionTab(view:SessionView,path:String,mark:WorldBookmark,last:List<String> = emptyList()):String {
    val recent=last.takeIf { it.size==3 && it[0]==view.myRole && it[1]==path && '?' !in path }?.last()
    val requested=sessionModes[path.substringAfter("?view=","").substringBefore('&')]
    if (!view.master) return (requested ?: recent)?.takeIf { it in playerTabs } ?: "Партия"
    return requested ?:
        recent?.takeUnless { it=="Инвентарь" } ?: worldTabs[mark.section] ?: sessionModes[mark.primary] ?: "Сюжет"
}

@Composable
private fun SessionSurface(owner:String?,view:SessionView?,content:@Composable ColumnScope.(TimerDeck?)->Unit) {
    val scope=rememberCoroutineScope()
    val memory=remember(owner) {
        owner?.let { ArtworkMemory<ImageBitmap>(scope) { image -> image.width.toLong()*image.height*4 } }
    }
    DisposableEffect(memory) { onDispose { memory?.clear() } }
    CompositionLocalProvider(LocalSessionArtwork provides memory) {
        val timers=if (owner!=null && view!=null && view.master) key(owner) { rememberTimers(view) } else null
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) { content(timers) }
            if (timers!=null) TimerWindows(timers)
        }
    }
}

@Composable
internal fun SessionPage(id: String, requested: Long?, reader:@Composable (SessionView,@Composable ()->Unit)->Unit, music: @Composable (SessionView, Boolean, () -> Unit) -> Unit, maps: @Composable (SessionView, MapBook, Long?, (JsonObject)->Unit) -> Unit) {
    val nav = LocalNav.current
    val repo = LocalSpace.current.sessions
    val positions = LocalSpace.current.worldPositions
    val epochs=LocalSpace.current.formDrafts.worldEpochs
    val currentEpochs by epochs.collectAsState()
    val request = rememberRequest(repo,id) {
        val epoch=epochs.value[id]
        val session = repo.get(id)
        Triple(session,if (session.master) positions.read(session) else WorldBookmark(),epoch)
    }
    val stream = remember(repo, id) { repo.live(id) }
    val live by stream.collectAsState(LiveSession())
    if (live.revoked || request.value==null && request.failure!=null && !request.loading) {
        val title=when {
            live.revoked || request.failureStatus in setOf(401,403) -> "Доступ к сессии закрыт"
            request.failureStatus==404 -> "Сессия не найдена"
            else -> "Не удалось открыть сессию"
        }
        Page {
            PageNotice(title,if (live.revoked) "Ваши персонажи остались в аккаунте." else request.failure.orEmpty(),
                "К моим сессиям",{ nav.replace("/sessions") }) {
                if (!live.revoked) ShareTextButton(request::retry) { Text("Повторить") }
            }
        }
        return
    }
    LaunchedEffect(live.reload) { if (live.reload > 0) request.retry() }
    val action = rememberAction()
    val owner=request.value?.takeIf { (view,_,epoch) -> view.master && epoch==currentEpochs[id] }?.first?.session?.uuid
    SessionSurface(owner,request.value?.first) { timers ->
        Loaded(request) { (view,saved,_) ->
            if (view.master && owner==null) {
                Page {
                    ShareHeading("Доступ к материалам мастера изменился")
                    ShareButton(request::retry,enabled=!request.loading) { Text("Проверить доступ") }
                    ShareTextButton({ nav.replace("/sessions") }) { Text("К моим сессиям") }
                }
                return@Loaded
            }
            val session = view.session
            val participants = live.participants ?: view.participants
            val missing = !view.master && view.myCharUuid != null && live.connected &&
                participants.none { it.text("charUuid") == view.myCharUuid }
            LaunchedEffect(missing) { if (missing) request.retry() }
            if (missing) {
                Page { ShareHint("Состав партии изменился."); ShareTextButton(request::retry) { Text("Обновить") } }
                return@Loaded
            }
            var mark by remember(id,view.myRole) { mutableStateOf(saved.atAddress(nav.current)) }
            var last by rememberSaveable(id,view.myRole) { mutableStateOf(emptyList<String>()) }
            var tab by remember(id,view.myRole) { mutableStateOf(sessionTab(view,nav.current,mark,last)) }
            var applied by remember(id,view.myRole) { mutableStateOf(nav.current) }
            SideEffect { last=listOf(view.myRole,applied,tab) }
            val guard=remember(id,view.myRole) { WorldGuard() }
            DisposableEffect(nav,nav.current,guard) {
                val dispose=nav.protectExit(guard::defer)
                onDispose { dispose() }
            }
            guard.Dialog()
            var battleOverWorld by remember(view.myRole) { mutableStateOf(false) }
            val desktop=LocalWindow.current==ShareWindow.Desktop
            var inventoryOpen by remember(id,view.myRole,nav.current) { mutableStateOf(false) }
            // LocalWindow changes inside layout. Dispose popup layers only after that pass finishes.
            var stockInPanel by remember { mutableStateOf(desktop) }
            LaunchedEffect(desktop) {
                withFrameNanos { }
                stockInPanel=desktop
            }
            fun show(position:WorldBookmark) {
                mark=position
                tab=worldTabs[position.section] ?: "Сюжет"
                battleOverWorld=false
                nav.sessionView(id,position.query())
                applied=nav.current
            }
            fun switch(next:String) {
                if (next=="Инвентарь" && view.master) {
                    inventoryOpen=!inventoryOpen
                    return
                }
                inventoryOpen=false
                val kind=worldTabs.entries.find { it.value==next }?.key
                if (kind!=null && view.master) {
                    show(if (mark.section==kind) mark else mark.select(kind))
                    return
                }
                battleOverWorld=next=="Бой" && tab in worldTabs.values && view.master
                if (battleOverWorld) return
                tab=next
                if (view.master && mark.section!=null) mark=mark.select(null)
                val target=sessionModes.entries.firstOrNull { it.value==next }?.key
                nav.sessionView(id,if (target==null || target=="story") "" else "?view=$target")
                applied=nav.current
            }
            fun select(next:String) {
                if (next=="Бой" || next==tab || next=="Инвентарь") switch(next)
                else guard.leave { switch(next) }
            }
            SessionNotices(id, live, tab == "Хроника") { select("Хроника") }
            LaunchedEffect(nav.current,view.myRole) {
                if (nav.current!=applied) {
                    applied=nav.current
                    if (view.master) mark=if ('?' in applied) mark.atAddress(applied) else mark.select(null)
                    tab=sessionTab(view,applied,mark)
                    battleOverWorld=false
                }
            }
            LaunchedEffect(mark,tab,view.myRole) {
                if (view.master) {
                    val primary=sessionModes.entries.firstOrNull { it.value==tab }?.key
                    try { positions.save(view,mark.copy(primary=primary)) } catch (e:Exception) { e.explanation() }
                }
            }
            val canvas = remember(view.session.uuid,view.myRole) { StoryCanvasState() }
            val boards=LocalSpace.current.storyBoards
            LaunchedEffect(canvas,canvas.restored,canvas.arcId,canvas.chapter,canvas.scene) {
                if (view.master && (canvas.restored || canvas.chapter!=null || canvas.arcId!=null)) {
                    canvas.restored=true
                    val arc=canvas.chapter?.get("arcId").referenceId() ?: canvas.arcId
                    val position=StoryPosition(arc,canvas.chapter?.recordId(),canvas.scene?.recordId())
                    try { boards.save(view,position) } catch (e:Exception) { e.explanation() }
                }
            }
            val profile = sessionProfile(view)
            val pages = remember(profile,view.myCharUuid != null,view.currentChapter != null) {
                sessionPages(view.master,view.myCharUuid != null,view.currentChapter != null,profile.device == "mobile")
            }
            val guide = rememberGuide(profile,pages,!request.loading)
            // Manual replay may start over an unsaved graph layout. Leave its editor mounted.
            val temporaryTab = guide.page?.tab?.takeUnless { guide.manual }
            val compactStock=inventoryOpen && !stockInPanel && guide.page==null
            val label = (temporaryTab ?: tab).takeIf { view.master || it in playerTabs } ?: "Партия"
            LaunchedEffect(label) { if (label!="Бой") canvas.combatSource=null }
            val kind=worldTabs.entries.find { it.value==label }?.key
            val display=if (view.master && (label=="Экран" || kind==StoryKind.Material)) sessionDisplay(view) else null
            var reserves by remember(id, view.myRole) { mutableStateOf(false) }
            val visible = kind != null || label in setOf("Сюжет", "Бой") || reserves
            if (view.master && visible) SideEffect { canvas.encounter.mounted = true }
            val desk = if (view.master && (visible || canvas.encounter.mounted))
                rememberEncounter(view, participants, canvas.encounter, battleOverWorld || label == "Бой" || reserves)
                else null
            val active=when {
                compactStock -> "Инвентарь"
                battleOverWorld -> "Бой"
                else -> label
            }
            TableHeader(view,active,::select,request::retry,guide,timers,
                { reserves = true },inventoryOpen && stockInPanel,{ inventoryOpen=false },stock={ processing ->
                    ExchangePage(view,participants,live,processing=processing,stockPanel=true)
                }) { nav.go("/sessions") }
            val roster = rosterActions(view, participants, request::retry)
            if (reserves && desk != null) ReserveOverlay(desk, roster, { reserves = false }, ::select)
            if (desk != null) desk.state.experienceTargets?.let { ExperienceDialog(desk, it) }
            if (desk != null) ImpactDialogs(desk)
            if (desk != null) desk.state.healthFocus?.let { focus -> key(focus.uid) { NpcHealthEditor(desk,focus) } }
            if (desk != null) desk.state.initiativeFocus?.let { focus -> key(focus.uid) { InitiativeEditor(desk,focus) } }
            if (desk != null) desk.state.conditionTarget?.let { NpcConditionPicker(desk, it) }
            if (desk != null) desk.state.challengeSetup?.let { ChallengeSetup(desk, it) }
            if (desk != null) desk.state.edit?.let { command -> key(command) { NpcCommandDialog(desk, command) } }
            if (live.reconnecting) {
                ShareHint("Восстанавливаем связь с сессией. Данные могут устареть.",
                    Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=6.dp))
            }
            if (view.master) music(view,label == "Музыка" && !compactStock) { select("Музыка") }
            if (label!="Музыка" || compactStock) WorkspaceLayer(Modifier.fillMaxSize().sharePageTransition(label to battleOverWorld),
                covered=compactStock,inventory={ ExchangePage(view,participants,live) }) {
                key(view.myRole, if (kind==null) label else "world") {
                    if (view.master && kind!=null) {
                        Box(Modifier.fillMaxSize()) {
                            StoryWorkspace(requireNotNull(desk),canvas,roster,request::retry,::select,::show) {
                                CompositionLocalProvider(LocalSessionDisplay provides display) {
                                    WorldPage(view,kind,mark,request.revision,guard,::show,reader) { chapter,scene ->
                                        canvas.enterFromWorld(chapter,scene,mark)
                                        select("Сюжет")
                                    }
                                }
                            }
                            if (battleOverWorld) Column(Modifier.fillMaxSize().background(Share.colors.background)) {
                                ShareTextButton({ battleOverWorld=false }) { Text("Вернуться · "+label) }
                                BattleDesk(requireNotNull(desk), roster)
                            }
                        }
                    } else if (view.master && label == "Сюжет") {
                        StoryWorkspace(requireNotNull(desk),canvas,roster,request::retry,::select,::show)
                    } else if (view.master && label == "Дневник") {
                        SessionDiary(view,requested)
                    } else if (view.master && label in setOf("Карты", "Мир")) {
                        maps(view.copy(participants=participants),if (label=="Карты") MapBook.Table else MapBook.World,
                            (canvas.chapter ?: view.currentChapter)?.get("id").referenceId()) { chapter ->
                            canvas.scene=null
                            canvas.arcId=chapter["arcId"].referenceId()
                            canvas.chapter=chapter
                            select("Сюжет")
                        }
                    } else if (view.master && label == "Бой") {
                        BattleDesk(requireNotNull(desk), roster, canvas.combatSource)
                    } else if (label=="Хроника") {
                        reader(view) {
                            Column(Modifier.fillMaxSize()) {
                                if (live.connected || live.events.isNotEmpty()) ChronicleEvents(view,live.events)
                                else SessionHistory(view,repo)
                            }
                        }
                    } else Page {
                        when (label) {
                            "Экран" -> DisplaySettings(view, requireNotNull(display), live.screens.takeIf { live.connected })
                            "Настройки" -> SessionPreferences(view, request::retry, guide::start)
                            "Партия" -> {
                                if (view.master) {
                                    InviteTools(session.inviteCode)
                                    live.screens?.let { ShareHint("Подключено экранов · $it") }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        ShareTextButton(publicScreenLink(session.displayCode).open) { Text("Экран игроков") }
                                        ShareTextButton(publicScreenLink(session.displayCode,map=true).open) { Text("Карта") }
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
                                    ShareTile(Modifier.fillMaxWidth().guideControl("session-chapter",guide.page?.target)) {
                                        Kicker(chapter.text("arcName"))
                                        ShareHeading(chapter.label())
                                        ShareHint(plain(chapter.text("description")))
                                    }
                                }
                                PartyMembers(view, participants, roster,guide.page?.target,desk?.defenses)
                                if (!view.master) MeetingSchedule(view,guide.page?.target)
                            }
                            "Кубики" -> Dice()
                            "Таймеры" -> if (timers!=null) Timers(timers)
                            "Общение" -> ExchangePage(view, participants, live)
                        }
                    }
                }
            }
        }
    }
}

/** Preserve the camera and unsaved graph while the bag covers the narrow workspace. */
@Composable
private fun WorkspaceLayer(
    modifier:Modifier,covered:Boolean,inventory:@Composable ()->Unit,content:@Composable BoxScope.()->Unit,
) {
    Box(modifier) {
        val hidden=if (covered) Modifier.clearAndSetSemantics { }.focusProperties { canFocus=false }
            .drawWithContent { } else Modifier
        Box(Modifier.matchParentSize().then(hidden),content=content)
        if (covered) Box(Modifier.matchParentSize().background(Share.colors.background)) {
            Page { inventory() }
        }
    }
}

@Composable
private fun SessionHistory(view:SessionView, repo: Sessions) {
    val id=view.session.uuid
    val data = rememberRequest(id) { repo.events(id) }
    Loaded(data) { doc ->
        val rows = doc["events"].arrayValue().filterIsInstance<JsonObject>()
        ChronicleEvents(view,rows)
    }
}
