package ru.dndshare.preview.sessions

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import kotlin.random.Random
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.EncounterBoard
import ru.dndshare.client.session.importBlock
import ru.dndshare.client.session.autoRollNpcHp
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun StoryWorkspace(
    view: SessionView, participants: List<JsonObject>, state: StoryCanvasState,
    refresh: () -> Unit, select: (String) -> Unit, content: (@Composable () -> Unit)?=null,
) {
    val wide = LocalWindow.current == ShareWindow.Desktop
    var panel by rememberSaveable(wide) { mutableIntStateOf(if (wide) 1 else 0) }
    var adding by remember { mutableStateOf(false) }
    val space = LocalSpace.current
    val repo = space.encounters
    val request = rememberRequest(view.session.uuid) { repo.load(view) }
    val queued = rememberRequest(view.session.uuid,request.value) { repo.pending(view) != null }
    val action = rememberAction()
    val ready = request.value != null && queued.value == false && !action.busy && !request.loading
    fun apply(change: (EncounterBoard) -> EncounterBoard) {
        val snapshot = request.value ?: return
        if (!ready) return
        action.run {
            try {
                request.value = repo.apply(view,snapshot,change(snapshot.board.reconcile(participants)))
            } catch (problem: Problem) {
                if (problem.status in setOf(403,404)) request.value = null
                throw problem
            } finally { queued.retry() }
        }
    }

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
            if (action.error != null || queued.value == true || request.failure != null)
                rail("Проверить",Res.drawable.lucide_refresh_cw,false) { panel = 2 }
        }
        VerticalDivider(color = Share.colors.border)
        val drawer: @Composable () -> Unit = {
            Column(Modifier.fillMaxHeight().width(324.dp).background(Share.colors.surface).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (panel == 1) "Игроки" else "Запас",Modifier.weight(1f),style = MaterialTheme.typography.titleMedium)
                    ShareIconButton({ request.retry(); queued.retry() },enabled = !action.busy) {
                        Icon(painterResource(Res.drawable.lucide_refresh_cw),"Обновить")
                    }
                    ShareIconButton({ panel = 0 }) { Icon(painterResource(Res.drawable.lucide_panel_left_close),"Свернуть") }
                }
                Feedback(action)
                if (queued.value == true) {
                    ShareHint("Изменение боя ещё не подтверждено.")
                    ShareSecondaryButton({ action.run {
                        try { request.value = repo.retry(view) } finally { queued.retry() }
                    } },enabled = !action.busy) { Text("Проверить сохранение") }
                }
                Loaded(request) { saved ->
                    val board = remember(saved,participants) { saved.board.reconcile(participants) }
                    val player = panel == 1
                    val rows = board.rows.filter { row ->
                        if (player) row.text("type") == "player"
                        else row.text("type") != "player" && row.text("position") == "reserve"
                    }
                    val ids = rows.mapNotNull { it["itemId"].referenceId() }.toSet()
                    val models = rememberRequest(ids) { space.catalogue.itemsByIds(ids) }
                    var healthId by remember(panel) { mutableStateOf<String?>(null) }
                    val selection = remember(panel,board) { mutableStateListOf<String>() }
                    val roster = participants.associateBy { it["charId"].referenceId() }
                    if (rows.isEmpty()) ShareHint(if (player) "Пригласите игроков в партию." else "В запасе пока никого нет.")
                    else {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            ShareCheckbox(selection.size == rows.size,{
                                selection.clear()
                                if (it) selection.addAll(rows.map { row -> row.text("uid") })
                            })
                            Text(if (selection.isEmpty()) "Все" else "Выбрано · " + selection.size)
                        }
                        if (selection.isNotEmpty()) FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            val chosen = selection.toSet()
                            ShareSecondaryButton({
                                apply { old ->
                                    val red = view.session.systemName?.contains("cyberpunk",true) == true
                                    old.move(chosen,"combat") { row ->
                                        Random.nextInt(1, if (red) 11 else 21) +
                                            row.initiativeBonus(red,roster[row["charId"].referenceId()],models.value?.get(row["itemId"].referenceId()))
                                    }
                                }
                            },enabled = ready) { Text("На сцену") }
                            ShareTextButton({ selection.clear() }) { Text("Сбросить") }
                        }
                    }
                    LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        items(rows,key={it.text("uid")}) { row ->
                            val uid = row.text("uid")
                            val member = roster[row["charId"].referenceId()]
                            val title = member?.participantName() ?: row["override"].objectValue().text("name").ifBlank {
                                models.value?.get(row["itemId"].referenceId())?.name ?: "Участник"
                            }
                            val selected = uid in selection
                            ShareTile(Modifier.fillMaxWidth(),selected=selected,onClick={
                                if (selected) selection.remove(uid) else selection.add(uid)
                            },padding=PaddingValues(8.dp),color=Share.colors.header) {
                                Row(verticalAlignment=Alignment.CenterVertically) {
                                    ShareCheckbox(selected,null)
                                    Spacer(Modifier.width(10.dp))
                                    Text(title,Modifier.weight(1f))
                                    if (row.text("position")=="combat") ShareHint("Сцена")
                                }
                                if (member != null) ParticipantHealth(view, member)
                                if (row.text("type") == "npc") {
                                    val model = models.value?.get(row["itemId"].referenceId())
                                    EncounterHealthBar(row, model) { healthId = uid }
                                    if (healthId == uid) EncounterHealthDialog(row, model, title, board,
                                        ready, { healthId = null }) { next -> apply { next } }
                                }
                            }
                        }
                    }
                    ShareTextButton({ select(if (player) "Партия" else "Бой") }) {
                        Text(if (player) "Управление партией" else "Перейти к бою")
                    }
                }
            }
        }
        if (wide && panel != 0) drawer()
        Box(Modifier.weight(1f).fillMaxHeight()) {
            if (content!=null) content()
            else StoryPage(view,state,refresh,ready) { block ->
                val snapshot=request.value ?: throw Problem(409,"Обновите бой перед добавлением.")
                val ids=block.blockEntries().mapNotNull { it["itemId"].referenceId() }.toSet()
                val items=space.catalogue.itemsByIds(ids)
                val updated=try {
                    snapshot.board.reconcile(participants).importBlock(block,items,view.session.settings.autoRollNpcHp())
                } catch (e: IllegalArgumentException) {
                    throw Problem(400,e.message ?: "Проверьте существ.")
                }
                try {
                    request.value=repo.apply(view,snapshot,updated)
                    state.combatSource=listOfNotNull(state.chapter?.recordTitle(),state.scene?.recordTitle(),
                        block.recordTitle()).joinToString(" · ")
                    select("Бой")
                } catch (error:Problem) {
                    if (error.status==409) request.retry()
                    if (error.status in setOf(401,403,404)) request.value=null
                    throw error
                } finally { queued.retry() }
            }
            if (!wide && panel != 0) {
                Box(Modifier.fillMaxSize().background(Share.colors.background.copy(alpha=.65f))
                    .clickable { panel=0 })
                drawer()
            }
        }
    }
    if (adding) NewCombatant(view.session,{ adding = false }) { item,name,hp,side,count,autoHp ->
        adding = false
        panel = 2
        apply { it.add(item,name,hp,side,count,autoHp) }
    }
}
