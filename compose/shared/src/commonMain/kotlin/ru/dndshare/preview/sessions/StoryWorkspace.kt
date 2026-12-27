package ru.dndshare.preview.sessions

import androidx.compose.foundation.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import kotlin.random.Random
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun StoryWorkspace(
    desk: EncounterSession, state: StoryCanvasState,
    refresh: () -> Unit, select: (String) -> Unit, content: (@Composable () -> Unit)?=null,
) {
    val wide = LocalWindow.current == ShareWindow.Desktop
    val space = LocalSpace.current
    val view = desk.view
    val ready = desk.ready
    var panel by remember(wide) { mutableIntStateOf(desk.state.panel ?: if (wide) 1 else 0) }
    SideEffect { desk.state.panel = panel }
    var adding by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(76.dp).fillMaxHeight().background(Share.colors.header).verticalScroll(rememberScrollState())
            .padding(6.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
            @Composable fun rail(title: String,icon: DrawableResource,active: Boolean,enabled: Boolean = true,onClick: () -> Unit) {
                ShareTile(Modifier.fillMaxWidth().heightIn(min = 64.dp),onClick=onClick,enabled=enabled,
                    color=if (active) Share.colors.accent else Share.colors.header,padding=PaddingValues(3.dp)) {
                    Column(Modifier.fillMaxWidth().heightIn(min=58.dp),horizontalAlignment=Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center) {
                        Icon(painterResource(icon),null,Modifier.size(21.dp))
                        Text(title,style=MaterialTheme.typography.labelSmall,maxLines=2)
                    }
                }
            }
            rail("Игроки",Res.drawable.lucide_users,panel == 1) { panel = if (panel == 1) 0 else 1 }
            rail("Запас",Res.drawable.lucide_box,panel == 2) { panel = if (panel == 2) 0 else 2 }
            rail("Добавить",Res.drawable.lucide_plus,false,ready) { adding = true }
            if (desk.needsAttention)
                rail("Проверить",Res.drawable.lucide_refresh_cw,false) { panel = 2 }
        }
        VerticalDivider(color = Share.colors.border)
        val drawer: @Composable () -> Unit = {
            Column(Modifier.fillMaxHeight().width(324.dp).background(Share.colors.surface).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (panel == 1) "Игроки" else "Запас",Modifier.weight(1f),style = MaterialTheme.typography.titleMedium)
                    ShareIconButton(desk::refresh) {
                        Icon(painterResource(Res.drawable.lucide_refresh_cw),"Обновить")
                    }
                    ShareIconButton({ panel = 0 }) { Icon(painterResource(Res.drawable.lucide_panel_left_close),"Свернуть") }
                }
                ReserveRoster(desk, panel == 1, select = select)
            }
        }
        if (wide && panel != 0) drawer()
        Box(Modifier.weight(1f).fillMaxHeight()) {
            if (content!=null) content()
            else StoryPage(view,state,refresh,ready) { block ->
                val ids=block.blockEntries().mapNotNull { it["itemId"].referenceId() }.toSet()
                val items=space.catalogue.itemsByIds(ids)
                desk.importBlock(block,items)
                state.combatSource=listOfNotNull(state.chapter?.recordTitle(),state.scene?.recordTitle(),
                    block.recordTitle()).joinToString(" · ")
                select("Бой")
            }
            if (!wide && panel != 0) {
                Box(Modifier.fillMaxSize().background(Share.colors.background.copy(alpha=.65f))
                    .clickable { panel=0 })
                drawer()
            }
        }
    }
    if (adding) AddToHome(desk, { adding = false }) { panel = 2 }
}

@Composable
internal fun AddToHome(desk: EncounterSession, close: () -> Unit, done: () -> Unit) {
    NewCombatant(desk.view.session, close) { item, name, hp, side, count, autoHp ->
        val board = desk.board ?: return@NewCombatant
        if (!desk.ready) return@NewCombatant
        val home = EncounterReserves(board).resolve(desk.state.home)
        desk.apply(board.addToReserve(home) { it.add(item, name, hp, side, count, autoHp) })
        close()
        done()
    }
}

@Composable
internal fun ColumnScope.ReserveRoster(desk: EncounterSession, player: Boolean, embedded: Boolean = false, select: (String) -> Unit) {
    val space = LocalSpace.current
    val view = desk.view
    val state = desk.state
    if (!embedded) desk.FeedbackPanel()
    Loaded(desk.request) {
        val board = desk.board ?: return@Loaded
        val homes = state.bind(board)
        val rows = if (player) board.rows.filter { it.text("type") == "player" }
            else homes.members(state.home).filterNot { it.text("position") == "dead" }
        val roster = desk.participants.associateBy { it["charId"].referenceId() }
        val ids = remember(board,desk.participants) { board.rosterItems(desk.participants) }
        val models = rememberRequest(ids) { space.catalogue.itemsByIds(ids) }
        var healthId by remember(player) { mutableStateOf<String?>(null) }
        if (!player) ReserveStrip(state, homes, desk.ready, desk::apply)
        val red = view.session.systemName?.contains("cyberpunk",true) == true
        val roll: (JsonObject) -> Int = { row ->
            Random.nextInt(1, if (red) 11 else 21) +
                row.initiativeBonus(red,roster[row["charId"].referenceId()],models.value?.get(row["itemId"].referenceId()))
        }
        EncounterActions(desk, board, homes, rows, desk.ready, roll) { desk.apply(it) }
        if (rows.isEmpty()) ShareHint(if (player) "Пригласите игроков в партию." else "В запасе пока никого нет.")
        val nav = LocalNav.current
        val home = homes.resolve(state.home)
        val drag = remember(board, player, home) {
            EncounterDrag(board, if (player) EncounterLane.Players else EncounterLane.Reserve, home)
        }
        val list = rememberLazyListState()
        Column(Modifier.fillMaxWidth().weight(1f)) {
            DragViewport(drag, desk, list, roll, Modifier.fillMaxWidth().weight(1f)) {
                LazyColumn(Modifier.fillMaxSize(), state = list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(rows, key = { it.text("uid") }) { row ->
                        val uid = row.text("uid")
                        val member = roster[row["charId"].referenceId()]
                        val model = models.value?.get(row["itemId"].referenceId())
                        val title = member?.participantName() ?: row["override"].objectValue().text("name").ifBlank {
                            model?.name ?: "Участник"
                        }
                        val selected = uid in state.selected
                        var menu by remember { mutableStateOf(false) }
                        ShareTile(Modifier.fillMaxWidth().then(drag.row(uid)).semantics {
                            if (desk.ready && row.text("position") != "dead") customActions = drag.accessibleMoves(uid) { desk.apply(it) }
                        }, selected = selected, onClick = { menu = true },
                            padding = PaddingValues(start = 0.dp, top = 6.dp, end = 8.dp, bottom = 6.dp), color = Share.colors.header) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.width(48.dp).height(72.dp)
                                    .semantics { contentDescription = "Выбрать · $title" }
                                    .toggleable(selected, role = Role.Checkbox) { state.toggle(uid) }, contentAlignment = Alignment.Center) {
                                    ShareCheckbox(selected, null)
                                }
                                ChallengeRow(desk, row, title) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (!player) NpcMark(row)
                                        Text(title,Modifier.weight(1f).then(drag.handle(uid, title, row.text("position") != "dead")).heightIn(min = 24.dp))
                                        if (row.text("position") == "combat") ShareHint("Сцена")
                                    }
                                    if (row.text("note").isNotBlank()) ShareHint(row.text("note"))
                                    if (member != null) ParticipantHealth(desk, member)
                                    if (!player) EncounterHealthBar(row, model) { healthId = uid }
                                    EncounterStatuses(desk, row, member, models.value.orEmpty())
                                }
                            }
                        }
                        if (menu) ShareActionMenu({ menu = false }, anchor = ShareMenuAnchor.Pointer, header = { ShareMenuLabel(title) }) {
                            if (member != null && member["canOpenSheet"] == JsonPrimitive(true))
                                ShareActionItem("Открыть лист", icon = { Icon(painterResource(Res.drawable.lucide_book_open), null) }) {
                                    menu = false
                                    nav.go(participantSheetAddress(view, member))
                                }
                            if (!player) {
                                ShareActionItem("Изменить хиты", icon = { Icon(painterResource(Res.drawable.lucide_heart), null) }) {
                                    menu = false; healthId = uid
                                }
                                ReserveDestination(homes, setOf(uid), desk.ready, { menu = false }) { desk.apply(it) }
                                NpcCommands(desk, row) { menu = false }
                            }
                            val stage = row.text("position") == "combat"
                            if (row.text("position") != "dead") ShareActionItem(if (stage) "Со сцены" else "На сцену", enabled = desk.ready,
                                icon = { Icon(painterResource(Res.drawable.lucide_swords), null) }) {
                                desk.apply(board.move(setOf(uid), if (stage) "reserve" else "combat", roll))
                                menu = false
                            }
                        }
                        if (!player && healthId == uid) EncounterHealthDialog(row, model, title, board,
                            desk, { healthId = null }) { desk.apply(it) }
                    }
                }
            }
            if (!embedded) ShareTextButton({ select(if (player) "Партия" else "Бой") }) {
                Text(if (player) "Управление партией" else "Перейти к бою")
            }
        }
    }
}

@Composable
internal fun ReserveOverlay(desk: EncounterSession, close: () -> Unit, select: (String) -> Unit) {
    var adding by remember { mutableStateOf(false) }
    FormDialog(onDismissRequest = close, title = { ShareHeading("Запасы") },
        confirmButton = { ShareButton({ adding = true }, enabled = desk.ready) { Text("Добавить NPC") } },
        dismissButton = { ShareTextButton(close) { Text("Закрыть") } }, text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 540.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ReserveRoster(desk, false) { close(); select(it) }
            }
        })
    if (adding) AddToHome(desk, { adding = false }) {}
}
