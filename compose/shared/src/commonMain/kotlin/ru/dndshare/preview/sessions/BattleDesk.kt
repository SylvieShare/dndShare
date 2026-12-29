package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import org.jetbrains.compose.resources.painterResource
import ru.sylvieshare.ui.*

@Composable
internal fun BattleDesk(desk: EncounterSession, source: String? = null) {
    val space = LocalSpace.current
    val view = desk.view
    val participants = desk.participants
    val state = desk.state
    val session = view.session
    val roster = participants.associateBy { it["charId"].referenceId() }
    var mode by rememberSaveable { mutableIntStateOf(if (source==null) 0 else 1) }
    var adding by remember { mutableStateOf(false) }
    var healthId by remember(session.uuid) { mutableStateOf<String?>(null) }
    var revivalId by remember(session.uuid) { mutableStateOf<String?>(null) }
    var stopping by remember { mutableStateOf(false) }
    Loaded(desk.request) {
        val board = desk.board ?: return@Loaded
        val homes = state.bind(board)
        val home = homes.resolve(state.home)
        val ids = remember(board,participants) { board.rosterItems(participants) }
        val catalogue = rememberRequest(ids) { space.catalogue.sheetItems(ids) }
        val items = catalogue.value.orEmpty()
        val canChange = desk.ready
        fun apply(next: () -> EncounterBoard) {
            if (canChange) desk.apply(next())
        }
        fun label(row: JsonObject) = roster[row["charId"].referenceId()]?.participantName()
            ?: row["override"].objectValue().text("name").ifBlank { items[row["itemId"].referenceId()]?.name.orEmpty() }
                .ifBlank { row.text("name") }.ifBlank { "Участник" }

        val reserves = board.rows.filter { row ->
            row.text("position") != "dead" && if (row.text("type") == "npc") homes.home(row) == home
                else home == DefaultReserve && row.text("position") == "reserve"
        }
        val current = board.order.getOrNull(board.turn)
        val dead = board.rows.filter { it.text("position") == "dead" }
        val groups = listOf(board.onStage,reserves,dead)
        val lane = if (mode == 0) EncounterLane.Scene else EncounterLane.Reserve
        val drag = remember(board, mode, home) { EncounterDrag(board, lane, home) }
        val controls: @Composable ColumnScope.() -> Unit = {
            if (source != null) ShareHint(source)
            desk.FeedbackPanel()
            if (board.active) {
                Kicker(if (board.round == 0) "Внезапность" else "Раунд " + board.round)
                Display(current?.let(::label) ?: "Нет активных участников", 26f)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShareSecondaryButton({ apply { board.advance(true) } }, enabled = canChange && current != null) { Text("Назад") }
                    ShareButton({ apply { board.advance(false) } }, enabled = canChange && (current != null || board.canFinishSurprise)) {
                        Text(if (board.canFinishSurprise) "Начать первый раунд" else "Следующий ход")
                    }
                    ShareTextButton({ stopping = true }, enabled = canChange) { Text("Завершить бой") }
                }
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShareButton({ desk.withInitiative { board.toggle(it) } },
                        enabled = canChange && board.rows.any { it.text("position") == "combat" }) { Text("Начать бой") }
                    val all = reserves.filter { it.text("position") == "reserve" }
                    if (all.isNotEmpty()) ShareSecondaryButton({
                        desk.withInitiative { roll -> board.move(all.map { it.text("uid") }.toSet(), "combat", roll) }
                    }, enabled = canChange) { Text("Всех на сцену") }
                }
            }
        }
        val list: @Composable ColumnScope.() -> Unit = {
            ScrollTabs(listOf("Сцена · " + board.onStage.size, "Запас · " + reserves.size, "Выбыли · " + dead.size),mode) { mode = it }
            if (mode == 1) ReserveStrip(state, homes, canChange, desk::apply)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (state.selected.isNotEmpty()) ShareIconButton({ adding = true }, enabled = canChange) {
                    Icon(painterResource(Res.drawable.lucide_plus), "Добавить NPC")
                } else ShareTextButton({ adding = true }, enabled = canChange) { Text("Добавить NPC") }
                EncounterActions(desk, board, homes, groups[mode], canChange) { desk.apply(it) }
            }
            if (groups[mode].isEmpty()) ShareHint(if (mode == 0) "Добавьте участников из запаса." else "Здесь пока никого нет.")
            groups[mode].forEachIndexed { index, row ->
                val uid = row.text("uid")
                val npc = row.text("type") == "npc"
                val player = roster[row["charId"].referenceId()]
                val position = row.text("position")
                val item = items[row["itemId"].referenceId()]
                var expanded by remember(uid) { mutableStateOf(false) }
                val chosen = uid in state.selected
                ShareTile(Modifier.fillMaxWidth().then(drag.row(uid)).semantics {
                    if (uid == board.current) stateDescription = "Сейчас ходит"
                    if (canChange && position != "dead") customActions = drag.accessibleMoves(uid) { desk.apply(it) }
                }, selected = uid == board.current,
                    color = if (chosen) Share.colors.highlight.copy(alpha = .16f) else Share.colors.surface,
                    padding = PaddingValues(start = 0.dp, top = 14.dp, end = 12.dp, bottom = 14.dp),
                    onClick = { expanded = !expanded }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(48.dp).height(60.dp)
                            .semantics { contentDescription = "Выбрать · " + label(row) }
                            .toggleable(chosen, role = Role.Checkbox) { state.toggle(uid) }, contentAlignment = Alignment.Center) {
                            ShareCheckbox(chosen, null)
                        }
                        ChallengeRow(desk, row, label(row)) {
                            val health: @Composable () -> Unit = {
                                if (npc) NpcVitals(view,row,catalogue) { healthId = uid }
                                else if (player != null) ParticipantHealth(desk, player)
                            }
                            BoxWithConstraints(Modifier.fillMaxWidth()) {
                                val inline = maxWidth >= 560.dp
                                val barWidth = (maxWidth * .42f).coerceAtMost(400.dp)
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Display((index + 1).toString(), 22f)
                                        if (player != null) Artwork(player.participantImage(), label(row), Modifier.size(32.dp), character = true)
                                        else if (item?.iconImageUrl != null) HandbookArtwork(item.iconImageUrl, label(row), Modifier.size(32.dp))
                                        if (npc) NpcMark(row)
                                        ShareTitle(label(row), Modifier.weight(1f).then(drag.handle(uid, label(row), position != "dead"))
                                            .heightIn(min = 24.dp), style = MaterialTheme.typography.titleMedium)
                                        if (inline) Box(Modifier.width(barWidth)) { health() }
                                        ShareHint("Иниц. " + row.text("initiative").ifBlank { "—" } + "   …",
                                            if (inline) Modifier.width(88.dp) else Modifier)
                                    }
                                    if (mode == 1 && position == "combat") ShareHint("На сцене")
                                    if (row.text("note").isNotBlank()) ShareHint(row.text("note"))
                                    if (!inline) health()
                                    EncounterStatuses(desk, row, player, items)
                                }
                            }
                        }
                    }
                }
                if (expanded) ActionMenu({ expanded=false },title={ ShareHeading(label(row)) }) {
                    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        if (npc) {
                            ShareActionItem(if (position == "dead") "Воскресить" else "Изменить хиты") {
                                expanded = false
                                healthId = uid
                            }
                            ReserveDestination(homes, setOf(uid), canChange, { expanded = false }) { desk.apply(it) }
                            NpcCommands(desk, row) { expanded = false }
                        } else if (player != null && player["canOpenSheet"] == JsonPrimitive(true)) {
                            val nav = LocalNav.current
                            if (position == "dead" && player.text("templateName") in setOf("CYBERPUNK_RED","DND5")) {
                                ShareActionItem("Вернуть в игру", enabled = canChange && player["version"].referenceId() != null,
                                    icon = { Icon(painterResource(Res.drawable.lucide_heart),null) }) {
                                    expanded = false
                                    revivalId = uid
                                }
                            }
                            ShareTextButton({ expanded=false;nav.go(participantSheetAddress(view, player)) }) { Text("Открыть лист") }
                        }
                        if (position != "dead") {
                            Counter("Инициатива",row["initiative"].number(),-1000..1000) { n ->
                                apply { board.change(uid) { JsonObject(it + ("initiative" to JsonPrimitive(n))) } }
                            }
                            if (!board.active) {
                                ShareSecondaryButton({ desk.withInitiative { roll -> board.change(uid) { JsonObject(it + ("initiative" to JsonPrimitive(roll(it)))) } } },
                                    enabled = canChange) { Text("Бросить инициативу") }
                            }
                            if (row["initiative"] != null && row["initiative"] !is JsonNull) {
                                ShareTextButton({ apply { board.change(uid) { JsonObject(it + ("initiative" to JsonNull)) } } },
                                    enabled = canChange) { Text("Сбросить инициативу") }
                            }
                            if (!board.active || board.round == 0) {
                                val marked = row["surprised"] == JsonPrimitive(true)
                                ShareValueRow("Внезапность", if (marked) "Да" else "Нет", onClick = {
                                    apply { board.change(uid) { JsonObject(it + ("surprised" to JsonPrimitive(!marked))) } }
                                })
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for ((target,name) in listOf("combat" to "На сцену", "reserve" to "В запас", "dead" to "Выбыл")) {
                                if (target != position && !(position == "dead" && (npc || player?.text("templateName") in setOf("CYBERPUNK_RED","DND5")))) ShareTextButton({ expanded=false;desk.withInitiative { board.move(setOf(uid), target, it) } },
                                    enabled = canChange) { Text(name) }
                            }
                        }
                    }
                }
            }
            revivalId?.let { id ->
                val row = board.rows.singleOrNull { it.text("uid") == id && it.text("position") == "dead" }
                val member = row?.let { roster[it["charId"].referenceId()] }
                if (row == null || member == null || member["canOpenSheet"] != JsonPrimitive(true))
                    LaunchedEffect(id) { revivalId = null }
                else key(id) { PlayerReturnDialog(desk,row,member) { revivalId = null } }
            }
            healthId?.let { id ->
                val row = board.rows.singleOrNull { it.text("uid") == id && it.text("type") == "npc" }
                if (row == null) LaunchedEffect(id) { healthId = null }
                else key(id) {
                    EncounterHealthDialog(row, items[row["itemId"].referenceId()], label(row), board,
                        desk, { healthId = null }) { next -> apply { next } }
                }
            }
        }
        BattleLayout(drag, desk, controls, list, mode == 0)
        if (adding) AddToHome(desk, { adding = false }) { mode = 1 }
        if (stopping) ShareDialog(onDismissRequest = { stopping = false }, title = { ShareHeading("Завершить бой?") },
            text = { Text("Раунд и инициатива сбросятся. Участники останутся на сцене.") },
            confirmButton = { ShareButton({
                stopping = false
                if (board.active) desk.withInitiative { board.toggle(it) }
            }, enabled = canChange) { Text("Завершить") } },
            dismissButton = { ShareTextButton({ stopping = false }) { Text("Отмена") } })
    }
}

@Composable
private fun BattleLayout(drag: EncounterDrag, desk: EncounterSession,
                         controls: @Composable ColumnScope.() -> Unit, list: @Composable ColumnScope.() -> Unit, scene: Boolean) {
    val scroll = rememberScrollState()
    val secondary = rememberScrollState()
    val spacing = Arrangement.spacedBy(12.dp)
    BoxWithConstraints(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp)) {
        val gap = EncounterScrollGap + 16.dp
        val split = maxWidth >= EncounterRosterMinWidth + gap + EncounterControlsMinWidth
        if (split) {
            val docked = scene && maxWidth >= EncounterRosterMinWidth * 2 + gap * 2 + EncounterControlsMinWidth
            val sidebar = if (docked) (maxWidth * .28f).coerceIn(EncounterRosterMinWidth, 400.dp) else 0.dp
            val available = maxWidth - gap - if (docked) sidebar + gap else 0.dp
            val roster = (available * .54f).coerceIn(EncounterRosterMinWidth, EncounterRosterWidth)
                .coerceAtMost(available - EncounterControlsMinWidth)
            val docks = remember(docked) { if (docked) CombatDocks() else null }
            CompositionLocalProvider(LocalCombatDocks provides docks) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    if (docked) Column(Modifier.width(sidebar).fillMaxHeight().padding(vertical = 16.dp), spacing) {
                        var player by rememberSaveable { mutableStateOf(false) }
                        ScrollTabs(listOf("Запасы", "Игроки"), if (player) 1 else 0) { player = it == 1 }
                        ReserveRoster(desk, player, embedded = true) {}
                    }
                    DragViewport(drag, desk, scroll, Modifier.width(roster).fillMaxHeight().zIndex(if (drag.active) 1f else 0f)) {
                        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(vertical = 16.dp), spacing, content = list)
                    }
                    Column(Modifier.widthIn(max = EncounterControlsMaxWidth).fillMaxWidth().verticalScroll(secondary)
                        .padding(vertical = 16.dp), spacing) {
                        Kicker("Управление боем")
                        controls()
                        HorizontalDivider(color = Share.colors.border)
                        ShareHint(if (drag.board.active) "Удерживайте имя, чтобы поменять порядок при равной инициативе."
                            else "Удерживайте имя для перемещения на сцену или в запас.")
                    }
                }
            }
        } else DragViewport(drag, desk, scroll, Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(vertical = 16.dp), spacing) {
                controls()
                list()
            }
        }
    }
}
