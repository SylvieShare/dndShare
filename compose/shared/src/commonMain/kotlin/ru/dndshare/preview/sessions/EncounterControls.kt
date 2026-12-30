package ru.dndshare.preview.sessions

import androidx.compose.foundation.*
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.model.*
import ru.dndshare.client.character.HealthPools
import ru.dndshare.client.session.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal data class NpcHealthFocus(val uid:String,val item:CatalogueItem?)
internal data class ImpactSummary(val rows:List<JsonObject>,val replayed:Boolean)

/** Owned by the session, never by a row or a particular screen width. */
internal class EncounterSelection {
    val confirmedHealth = mutableStateMapOf<String, Pair<JsonObject, HealthPools>>()
    var conditionTarget by mutableStateOf<JsonObject?>(null)
    var experienceTargets by mutableStateOf<Set<String>?>(null)
    var experienceResult by mutableStateOf<String?>(null)
    var damageSetup by mutableStateOf<Set<String>?>(null)
    var healthFocus by mutableStateOf<NpcHealthFocus?>(null)
    var historyUid by mutableStateOf<String?>(null)
    var impactSummary by mutableStateOf<ImpactSummary?>(null)
    var challengeSetup by mutableStateOf<Set<String>?>(null)
    var rollingAgain by mutableStateOf(false)
    var rollingSave by mutableStateOf(false)
    var rollingTitle by mutableStateOf("")
    var rolling by mutableStateOf(emptySet<String>())
    var challengeError by mutableStateOf<String?>(null)
    var edit by mutableStateOf<NpcCommand?>(null)
    var home by mutableStateOf(DefaultReserve)
    var selected by mutableStateOf(emptySet<String>())
    var mounted by mutableStateOf(false)
    var panel by mutableStateOf<Int?>(null)
    fun toggle(uid: String) {
        selected = if (uid in selected) selected - uid else selected + uid
    }
    fun clear() { selected = emptySet() }
}

@Composable
internal fun EncounterSelection.bind(board: EncounterBoard): EncounterReserves {
    val reserves = remember(board) { EncounterReserves(board) }
    LaunchedEffect(board) {
        home = reserves.resolve(home)
        selected = selected.intersect(board.rows.map { it.text("uid") }.toSet())
    }
    return reserves
}

private enum class ReserveEdit { Create, Rename, Remove }

@Composable
internal fun ReserveStrip(
    state: EncounterSelection, reserves: EncounterReserves, enabled: Boolean,
    save: (EncounterBoard, String) -> Unit,
) {
    val active = reserves.tabs.first { it.id == reserves.resolve(state.home) }
    var edit by remember(active.id) { mutableStateOf<ReserveEdit?>(null) }
    var menu by remember(active.id) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            for (tab in reserves.tabs) key(tab.id) {
                val focus = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
                val current = tab.id == active.id
                LaunchedEffect(current) { if (current) focus.bringIntoView() }
                ShareChip(current, { state.home = tab.id }, Modifier.bringIntoViewRequester(focus).widthIn(max = 160.dp)) {
                    Text(tab.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        ShareIconButton({ edit = ReserveEdit.Create }, enabled = enabled) {
            Icon(painterResource(Res.drawable.lucide_folder_plus), "Создать запас")
        }
        if (active.id != DefaultReserve) {
            ShareIconButton({ menu = true }, enabled = enabled) {
                Icon(painterResource(Res.drawable.lucide_ellipsis), "Настройки запаса")
            }
            if (menu) ShareActionMenu({ menu = false }, anchor = ShareMenuAnchor.Pointer) {
                ShareActionItem("Переименовать", icon = { Icon(painterResource(Res.drawable.lucide_pencil), null) }) {
                    menu = false; edit = ReserveEdit.Rename
                }
                ShareActionItem("Удалить вкладку", danger = true, icon = { Icon(painterResource(Res.drawable.lucide_trash), null) }) {
                    menu = false; edit = ReserveEdit.Remove
                }
            }
        }
    }
    val action = edit ?: return
    val create = action == ReserveEdit.Create
    val remove = action == ReserveEdit.Remove
    val original = remember(action) { active.name }
    var name by remember(action) { mutableStateOf(if (create) reserves.suggestedName() else original) }
    val stale = !create && original != active.name
    FormDialog(onDismissRequest = { edit = null }, title = {
        ShareHeading(when (action) {
            ReserveEdit.Create -> "Новый запас"
            ReserveEdit.Rename -> "Название запаса"
            ReserveEdit.Remove -> "Удалить вкладку?"
        })
    }, text = {
        Column {
            if (remove) Text("Все существа из «$original» (${reserves.members(active.id).size}) вернутся в «Запас». Их хиты и положение в бою сохранятся.")
            else ShareLabeledField(name, { name = it.take(255).dropLastWhile { ch -> ch.isHighSurrogate() } }, "Название", Modifier.fillMaxWidth())
            if (stale) ShareHint("Название изменено в другом окне. Откройте настройки заново.")
        }
    }, confirmButton = {
        ShareButton({
            val next = when (action) {
                ReserveEdit.Create -> reserves.create(name)
                ReserveEdit.Rename -> reserves.rename(active.id, name)
                ReserveEdit.Remove -> reserves.remove(active.id)
            }
            val home = when (action) {
                ReserveEdit.Create -> EncounterReserves(next).tabs.last().id
                ReserveEdit.Rename -> active.id
                ReserveEdit.Remove -> DefaultReserve
            }
            save(next, home)
            edit = null
        }, enabled = enabled && !stale && name.isNotBlank() && (action != ReserveEdit.Rename || name.trim() != original),
            destructive = remove) { Text(if (remove) "Удалить вкладку" else if (create) "Создать" else "Сохранить") }
    }, dismissButton = { ShareTextButton({ edit = null }) { Text("Отмена") } })
}

@Composable
internal fun ReserveDestination(
    reserves: EncounterReserves, selected: Set<String>, enabled: Boolean, close: () -> Unit,
    save: (EncounterBoard) -> Unit,
) {
    if (selected.isEmpty() || reserves.tabs.size < 2) return
    ShareSubmenu("Другой запас", close, icon = { Icon(painterResource(Res.drawable.lucide_box), null) }) { done ->
        for (tab in reserves.tabs) {
            val current = reserves.members(tab.id).count { it.text("uid") in selected } == selected.size
            ShareActionItem(tab.name, enabled = enabled && !current, selected = current, icon = {
                Icon(painterResource(Res.drawable.lucide_box), null)
            }) { save(reserves.assign(selected, tab.id)); done() }
        }
    }
}

@Composable
internal fun EncounterActions(
    desk: EncounterSession, board: EncounterBoard, reserves: EncounterReserves, rows: List<JsonObject>,
    art:RosterPortraits, enabled: Boolean, save: (EncounterBoard) -> Unit,
) {
    val state = desk.state
    val visible = remember(rows) { rows.mapTo(mutableSetOf()) { it.text("uid") } }
    val targets = remember(board, state.selected) { EncounterTargets(board, state.selected) }
    var open by remember { mutableStateOf(false) }
    val selectedHere = visible.count { it in state.selected }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        ShareGroupCheckbox(visible.size,selectedHere,{ checked ->
            state.selected = if (checked) state.selected + visible else state.selected - visible
        },modifier = Modifier.semantics { contentDescription = "Выбрать всех в группе" })
        BoxWithConstraints(Modifier.weight(1f)) {
            val count=targets.rows.size
            val available=maxWidth
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(when {
                    count==0 -> "Все"
                    available>=210.dp -> "Выбрано · $count"
                    else -> "× $count"
                },Modifier.semantics { contentDescription="Выбрано участников: $count" },maxLines=1,overflow=TextOverflow.Ellipsis)
                if (count>0 && available>=56.dp) BoxWithConstraints(Modifier.weight(1f)) {
                    val size=if (maxWidth<60.dp) 24.dp else 30.dp
                    val limit=(maxWidth/size).toInt().coerceIn(0,8)
                    if (limit>0) PortraitStrip(art,targets.rows,size,limit)
                }
            }
        }
        if (board.challenge != null) ShareIconButton({ save(board.clearChallenge()); state.challengeError = null }, enabled = enabled) {
            Icon(painterResource(Res.drawable.lucide_dices), "Убрать испытание", tint = Share.colors.highlight)
        }
        if (targets.rows.isNotEmpty()) {
            ShareTextButton({ open = true }, enabled = enabled) { Text("Действия") }
            ShareIconButton(state::clear) { Icon(painterResource(Res.drawable.lucide_x), "Сбросить выбор") }
        }
    }
    if (open && targets.rows.isNotEmpty()) ShareActionMenu({ open = false }, anchor = ShareMenuAnchor.Pointer,width=320.dp) {
        @Composable fun preview(ids:Set<String>) {
            val subset=remember(targets,ids) { targets.rows.filter { it.text("uid") in ids } }
            PortraitStrip(art,subset,24.dp,3)
        }
        for ((target, label, icon) in listOf(
            Triple("combat", "На сцену", Res.drawable.lucide_swords),
            Triple("reserve", "Со сцены", Res.drawable.lucide_undo_2),
            Triple("dead", "Отметить выбывшими", Res.drawable.lucide_skull),
        )) {
            val ids = targets.moving(target)
            if (ids.isNotEmpty()) ShareActionItem("$label · ${ids.size}", enabled = enabled, danger = target == "dead",
                trailing = { preview(ids) }, icon = { Icon(painterResource(icon), null) }) {
                desk.withInitiative { board.move(ids, target, it) }
                open = false
            }
        }
        val eligible = targets.moving("dead")
        if (eligible.isNotEmpty()) ShareActionItem("Испытание · " + eligible.size, enabled = enabled, trailing={ preview(eligible) },
            icon = { Icon(painterResource(Res.drawable.lucide_dices), null) }) {
            state.challengeSetup = eligible
            open = false
        }
        if (eligible.isNotEmpty()) ShareActionItem("Нанести урон · " + eligible.size, enabled = enabled, trailing={ preview(eligible) },
            icon = { Icon(painterResource(Res.drawable.lucide_swords), null) }) {
            state.damageSetup = eligible
            open = false
        }
        val players = targets.rows.filter { it.text("type") == "player" && it.text("uid") in eligible }
            .mapTo(mutableSetOf()) { it.text("charUuid") }
        val allowed = desk.recipients(players)
        val recipients=allowed.mapTo(mutableSetOf()) { it.text("charUuid") }
        if (allowed.isNotEmpty()) ShareActionItem(
            (if (desk.view.session.systemName == "Cyberpunk") "Добавить IP" else "Добавить опыт") + " · " + allowed.size,
            enabled = enabled, trailing={
                preview(targets.rows.filter { it.text("charUuid") in recipients }.mapTo(mutableSetOf()) { it.text("uid") })
            }, icon = { Icon(painterResource(Res.drawable.lucide_award), null) }) {
            state.experienceTargets = recipients
            open = false
        }
        ReserveDestination(reserves, targets.npcs, enabled, { open = false }, save)
        if (targets.npcs.isNotEmpty()) ShareActionItem("Удалить NPC · " + targets.npcs.size, enabled = enabled, danger = true, trailing={ preview(targets.npcs) },
            icon = { Icon(painterResource(Res.drawable.lucide_trash), null) }) {
            state.edit = NpcCommand(NpcOperation.Delete, targets.rows.filter { it.text("uid") in targets.npcs })
            open = false
        }
        ShareActionItem("Сбросить выбор", icon = { Icon(painterResource(Res.drawable.lucide_x), null) }) {
            state.clear(); open = false
        }
    }
}
