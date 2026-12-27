package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import ru.dndshare.client.session.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*
import kotlin.random.Random

internal fun JsonObject.initiativeBonus(red: Boolean, player: JsonObject?, item: CatalogueItem?): Int {
    val values = player?.get("data").objectValue()["values"].objectValue()
    if (red) {
        if (player == null) return this["override"].objectValue()["redStats"].objectValue()["REF"].number()
        val role = values["roles"].arrayValue().find { it.objectValue().text("key") == "solo" }
        return values["stats"].objectValue()["REF"].number() + role.objectValue()["choices"].objectValue()["initiative"].number()
    }
    if (player != null) {
        val sheet = CharacterSheet("DND5",0,player["data"].objectValue(),0)
        return DndDerivedValues(sheet, emptyMap()).initiativeScore()
    }
    val dex = this["override"].objectValue()["dex"] ?: item?.data?.get("dex")
    return abilityModifier(dex.number(10))
}

@Composable
internal fun BattleDesk(view: SessionView, participants: List<JsonObject>,source:String?=null) {
    val space = LocalSpace.current
    val repo = space.encounters
    val session = view.session
    val red = session.systemName == "Cyberpunk"
    val request = rememberRequest(repo, session.uuid) { repo.load(view) }
    val queued = rememberRequest(repo, session.uuid) { repo.pending(view) != null }
    val action = rememberAction()
    val roster = participants.associateBy { it["charId"].referenceId() }
    var mode by rememberSaveable { mutableIntStateOf(if (source==null) 0 else 1) }
    if (source!=null) ShareHint(source)
    var adding by remember { mutableStateOf(false) }
    var healthId by remember(session.uuid) { mutableStateOf<String?>(null) }
    var stopping by remember { mutableStateOf(false) }
    LaunchedEffect(repo, session.uuid) {
        while (true) {
            delay(6000)
            if (!request.loading && !action.busy && queued.value == false) request.retry()
        }
    }
    fun perform(task: suspend () -> EncounterSnapshot) {
        action.run {
            try {
                request.value = task()
            } catch (problem: Problem) {
                if (problem.status in setOf(403,404)) request.value = null
                if (problem.status != 0) request.retry()
                throw problem
            } finally { queued.retry() }
        }
    }
    Feedback(action)
    if (queued.value == true) {
        ShareHint("Изменение боя ещё не подтверждено. Повтор не создаст вторую команду.")
        ShareButton({ perform { repo.retry(view) } }, busy = action.busy) { Text("Проверить сохранение") }
    }
    Loaded(request) { saved ->
        val board = remember(saved, participants) { saved.board.reconcile(participants) }
        val ids = board.rows.mapNotNull { it["itemId"].referenceId() }.toSet()
        val catalogue = rememberRequest(ids) { space.catalogue.itemsByIds(ids) }
        val items = catalogue.value.orEmpty()
        val canChange = queued.value == false && !queued.loading && !action.busy && !request.loading
        fun apply(next: () -> EncounterBoard) {
            if (canChange) perform { repo.apply(view, saved, next()) }
        }
        fun roll(row: JsonObject): Int = Random.nextInt(1, if (red) 11 else 21) +
            row.initiativeBonus(red,roster[row["charId"].referenceId()],items[row["itemId"].referenceId()])
        fun label(row: JsonObject) = roster[row["charId"].referenceId()]?.participantName()
            ?: row["override"].objectValue().text("name").ifBlank { items[row["itemId"].referenceId()]?.name.orEmpty() }
                .ifBlank { row.text("name") }.ifBlank { "Участник" }

        val current = board.order.getOrNull(board.turn)
        if (board.active) {
            Kicker(if (board.round == 0) "Внезапность" else "Раунд " + board.round)
            Display(current?.let(::label) ?: "Нет активных участников", 26f)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShareSecondaryButton({ apply { board.advance(true) } }, enabled = canChange && current != null) { Text("Назад") }
                ShareButton({ apply { board.advance(false) } }, enabled = canChange && current != null) { Text("Следующий ход") }
                ShareTextButton({ stopping = true }, enabled = canChange) { Text("Завершить бой") }
            }
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShareButton({ apply { board.toggle(::roll) } },
                    enabled = canChange && board.rows.any { it.text("position") == "combat" }) { Text("Начать бой") }
                val all = board.rows.filter { it.text("position") == "reserve" }
                if (all.isNotEmpty()) ShareSecondaryButton({
                    apply { board.move(all.map { it.text("uid") }.toSet(), "combat", ::roll) }
                }, enabled = canChange) { Text("Всех на сцену") }
            }
        }
        val reserves = board.rows.filter { it.text("position") == "reserve" }
        val dead = board.rows.filter { it.text("position") == "dead" }
        val groups = listOf(board.onStage,reserves,dead)
        ScrollTabs(listOf("Сцена · " + board.onStage.size, "Запас · " + reserves.size, "Выбыли · " + dead.size),mode) { mode = it }
        ShareTextButton({ adding = true }, enabled = canChange) { Text("Добавить NPC") }
        if (groups[mode].isEmpty()) ShareHint(if (mode == 0) "Добавьте участников из запаса." else "Здесь пока никого нет.")
        groups[mode].forEachIndexed { index, row ->
            val uid = row.text("uid")
            val npc = row.text("type") == "npc"
            val player = roster[row["charId"].referenceId()]
            val position = row.text("position")
            val item = items[row["itemId"].referenceId()]
            var expanded by remember(uid) { mutableStateOf(false) }
            ShareTile(Modifier.fillMaxWidth(), selected = uid == board.current, onClick = { expanded = !expanded }) {
                val health: @Composable () -> Unit = {
                    if (npc) EncounterHealthBar(row, item) { healthId = uid }
                    else if (player != null) ParticipantHealth(view, player)
                }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val inline = maxWidth >= 560.dp
                    val barWidth = (maxWidth * .42f).coerceAtMost(400.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Display((index + 1).toString(), 22f)
                            if (player != null) Artwork(player.participantImage(), label(row), Modifier.size(32.dp), character = true)
                            else if (item?.iconImageUrl != null) HandbookArtwork(item.iconImageUrl, label(row), Modifier.size(32.dp))
                            ShareTitle(label(row), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            if (inline) Box(Modifier.width(barWidth)) { health() }
                            ShareHint("Иниц. " + row.text("initiative").ifBlank { "—" } + "   …",
                                if (inline) Modifier.width(88.dp) else Modifier)
                        }
                        if (!inline) health()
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
                    } else if (player != null && player["canOpenSheet"] == JsonPrimitive(true)) {
                        val nav = LocalNav.current
                        ShareTextButton({ expanded=false;nav.go(participantSheetAddress(view, player)) }) { Text("Открыть лист") }
                    }
                    if (position != "dead") {
                        Counter("Инициатива",row["initiative"].number(),-1000..1000) { n ->
                            apply { board.change(uid) { JsonObject(it + ("initiative" to JsonPrimitive(n))) } }
                        }
                        if (!board.active) {
                            ShareSecondaryButton({ apply { board.change(uid) { JsonObject(it + ("initiative" to JsonPrimitive(roll(it)))) } } },
                                enabled = canChange) { Text("Бросить инициативу") }
                            val marked = row["surprised"] == JsonPrimitive(true)
                            ShareValueRow("Внезапность", if (marked) "Да" else "Нет", onClick = {
                                apply { board.change(uid) { JsonObject(it + ("surprised" to JsonPrimitive(!marked))) } }
                            })
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((target,name) in listOf("combat" to "На сцену", "reserve" to "В запас", "dead" to "Выбыл")) {
                            if (target != position && !(npc && position == "dead")) ShareTextButton({ expanded=false;apply { board.move(setOf(uid), target, ::roll) } },
                                enabled = canChange) { Text(name) }
                        }
                    }
                }
            }
        }
        healthId?.let { id ->
            val row = board.rows.singleOrNull { it.text("uid") == id && it.text("type") == "npc" }
            if (row == null) LaunchedEffect(id) { healthId = null }
            else key(id) {
                EncounterHealthDialog(row, items[row["itemId"].referenceId()], label(row), board,
                    canChange, { healthId = null }) { next -> apply { next } }
            }
        }
        if (adding) NewCombatant(session, close = { adding = false }) { record, name, hp, side, count, autoHp ->
            apply { board.add(record, name, hp, side, count, autoHp) }
            adding = false
            mode = 1
        }
        if (stopping) ShareDialog(onDismissRequest = { stopping = false }, title = { ShareHeading("Завершить бой?") },
            text = { Text("Раунд и инициатива сбросятся. Участники останутся на сцене.") },
            confirmButton = { ShareButton({
                stopping = false
                if (board.active) apply { board.toggle(::roll) }
            }, enabled = canChange) { Text("Завершить") } },
            dismissButton = { ShareTextButton({ stopping = false }) { Text("Отмена") } })
    }
}
