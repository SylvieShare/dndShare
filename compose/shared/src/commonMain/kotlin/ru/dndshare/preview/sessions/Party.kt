package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun NewCombatant(
    session: Campaign, close: () -> Unit, add: ((EncounterBoard)->EncounterBoard) -> Unit,
) {
    val space = LocalSpace.current
    val bestiary=session.systemName!="Cyberpunk" && session.systemId!=null && session.sourceVersionId!=null
    var manual by remember(bestiary) { mutableStateOf(!bestiary) }
    val draft=rememberManualNpc(session)
    var selected by remember { mutableStateOf<CatalogueItem?>(null) }
    var name by remember { mutableStateOf("") }
    var autoHp by remember(selected) { mutableStateOf(session.settings.autoRollNpcHp()) }
    val formula = selected?.takeUnless { manual }?.npcFormula().orEmpty()
    val rolling = formula.isNotBlank() && autoHp
    var hp by remember { mutableStateOf("10") }
    var side by remember { mutableStateOf("enemy") }
    var count by remember { mutableIntStateOf(1) }
    ShareDialog(
        onDismissRequest = close, title = { ShareHeading("Добавить в запас") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (bestiary) {
                    ScrollTabs(listOf("Бестиарий","Вручную"), if (manual) 1 else 0) { manual = it == 1 }
                    if (!manual) {
                        val ctx = GameContext(requireNotNull(session.systemId),session.systemName.orEmpty(),
                            requireNotNull(session.sourceVersionId),session.rulesVersion.orEmpty())
                        val result = rememberRequest(ctx) {
                            space.catalogue.offline(ctx.sourceId)?.filter(ctx.sourceVersionId,6L,"")
                                ?: space.catalogue.families(ctx,setOf(6L))
                        }
                        Loaded(result) { creatures ->
                            ChooseRow("Существо", creatures.map { it.id.toString() to it.name },
                                listOfNotNull(selected?.id?.toString())) { key ->
                                selected = creatures.first { it.id.toString() == key }
                                name = selected!!.name
                                hp = selected!!.initialNpcHp().toString()
                            }
                        }
                    }
                }
                if (manual) ManualNpcFields(draft) else ShareLabeledField(name,{ name = it.take(160) },"Имя")
                if (formula.isNotBlank()) Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("Бросить хиты · $formula", Modifier.weight(1f))
                    ShareSwitch(autoHp, { autoHp = it })
                }
                if (!manual && !rolling) ShareLabeledField(hp,{ hp = it.filter(Char::isDigit).take(7) },"Максимум хитов")
                Counter("Количество",count,1..50) { count = it }
                ChooseRow("Сторона",listOf("enemy" to "Противник","ally" to "Союзник","neutral" to "Нейтральный"),
                    listOf(side)) { side = it }
            }
        },
        confirmButton = { ShareButton({
            add { board ->
                if (manual) board.addManualNpc(draft.values(),side,count)
                else board.add(selected,name,if (rolling) requireNotNull(selected).initialNpcHp() else hp.toInt(),side,count,rolling)
            }
        },enabled=if (manual) draft.valid else selected!=null && name.isNotBlank() &&
            (rolling || (hp.toIntOrNull() ?: 0) in 1..1_000_000)) { Text("Добавить") } },
        dismissButton = { ShareTextButton(close) { Text("Отмена") } },
    )
}

@Composable
internal fun PartyMembers(view: SessionView, players: List<JsonObject>, refresh: () -> Unit, guideTarget:String?, shared:Request<Library>?) {
    val repo = LocalSpace.current.sessions
    val nav = LocalNav.current
    val action = rememberAction()
    var confirming by remember(view.session.uuid,view.master,view.myCharUuid) { mutableStateOf<JsonObject?>(null) }
    Box(Modifier.fillMaxWidth().guideControl("session-members",guideTarget)) {
        ShareHeading("Участники · " + players.size)
    }
    val redRules = rememberRedRules(view, players)
    val defenses=shared ?: rememberDefenseLibrary(view,players)
    val ids = players.mapNotNull { it["charId"].referenceId() }
    val palette = listOf("#7c5cff" to "Фиолетовый", "#5c95e8" to "Синий", "#4caf6e" to "Зелёный",
        "#efb858" to "Янтарный", "#df586b" to "Красный", "" to "Без метки")
    val bounds = remember(ids) { mutableMapOf<Long,Rect>() }
    var dragging by remember(ids) { mutableStateOf<Long?>(null) }
    var destination by remember(ids) { mutableStateOf<Long?>(null) }
    val canMove = view.master && !action.busy && ids.size==players.size && ids.size>1
    fun move(id: Long, index: Int) {
        if (!canMove || index !in ids.indices || ids[index]==id) return
        val next = ids.toMutableList()
        next.remove(id)
        next.add(index,id)
        action.run { repo.reorder(view,next); refresh() }
    }
    players.forEachIndexed { index, player ->
        val id = player["charId"].referenceId() ?: return@forEachIndexed
        key(id) {
            var expanded by remember { mutableStateOf(false) }
            val canOpen = player["canOpenSheet"] == JsonPrimitive(true)
            val color = player.text("color")
            val drag = if (!canMove) Modifier else Modifier.onGloballyPositioned { bounds[id]=it.boundsInRoot() }
                .pointerInput(ids,id) {
                    var y = 0f
                    fun clear() { dragging=null; destination=null }
                    detectDragGesturesAfterLongPress(
                        onDragStart = { y=(bounds[id]?.top ?: 0f)+it.y; dragging=id },
                        onDragCancel = ::clear,
                        onDragEnd = { destination?.let { move(id,ids.indexOf(it)) }; clear() },
                    ) { change, delta ->
                        change.consume()
                        y+=delta.y
                        destination = bounds.entries.firstOrNull { y in it.value.top..it.value.bottom }?.key
                    }
                }
            val border = if (color.isBlank()) Modifier else Modifier.border(2.dp,
                colorFromHex(color,Share.colors.border),MaterialTheme.shapes.medium)
            ShareTile(Modifier.fillMaxWidth().then(drag).then(border),selected=destination==id || dragging==id,
                onClick = if(view.master || canOpen) ({ expanded=true }) else null) {
                MemberIdentity(player,view.master || canOpen)
                MemberVitals(view,player,redRules,defenses)
            }
            if (expanded) ActionMenu({ expanded=false },title={ MemberIdentity(player,false) }) {
                Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    if (canOpen) ShareActionItem("Открыть лист",icon={ Icon(painterResource(Res.drawable.lucide_book_open),null) }) {
                        expanded=false
                        nav.go(participantSheetAddress(view, player))
                    }
                    if (view.master) {
                        Kicker("Цвет участника")
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                            for ((hex,label) in palette) ShareChip(color.equals(hex,true),{
                                expanded=false
                                action.run { repo.participantColor(view,id,hex.ifBlank { null }); refresh() }
                            },enabled=!action.busy) {
                                if (hex.isNotBlank()) {
                                    Box(Modifier.size(12.dp).background(colorFromHex(hex,Share.colors.muted),CircleShape))
                                    Spacer(Modifier.width(5.dp))
                                }
                                Text(label)
                            }
                        }
                        if (ids.size>1) Row {
                            for ((delta,title) in listOf(-1 to "Выше", 1 to "Ниже")) Box(Modifier.weight(1f)) {
                                ShareActionItem(title,enabled=canMove && index+delta in ids.indices,icon={
                                    Icon(painterResource(if (delta<0) Res.drawable.lucide_arrow_up else Res.drawable.lucide_arrow_down),null)
                                }) { expanded=false; move(id,index+delta) }
                            }
                        }
                        ShareActionItem("Исключить",danger=true,enabled=!action.busy,icon={
                            Icon(painterResource(Res.drawable.lucide_door_open),null)
                        }) { expanded=false; confirming=player }
                    }
                }
            }
        }
    }
    if (!view.master) ShareSecondaryButton({ confirming = JsonObject(emptyMap()) }) { Text("Покинуть сессию") }
    Feedback(action)
    confirming?.let { row ->
        if (view.master && players.none { it["charId"]==row["charId"] && it["charUuid"]==row["charUuid"] }) {
            LaunchedEffect(row) { confirming=null }
            return@let
        }
        val removal=rememberAction()
        fun dismiss() { if (!removal.busy) confirming=null }
        ShareDialog(onDismissRequest = ::dismiss,
            title = { ShareHeading(if (view.master) "Исключить участника?" else "Покинуть сессию?") },
            text = {
                Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    Text(if (view.master) row.participantName() + " потеряет доступ к этой сессии." else "Ваш лист останется в списке персонажей.")
                    Feedback(removal)
                }
            },
            confirmButton = { ShareButton({
                removal.run {
                    if (view.master) {
                        repo.kick(view, requireNotNull(row["charId"].referenceId()))
                        refresh()
                    } else { repo.leave(view); nav.replace("/sessions") }
                    confirming = null
                }
            }, destructive = true, busy = removal.busy) { Text(if (view.master) "Исключить" else "Выйти") } },
            dismissButton = { ShareTextButton(::dismiss,enabled=!removal.busy) { Text("Отмена") } })
    }
}

internal fun participantSheetAddress(view: SessionView, player: JsonObject): String {
    val path = "/char/" + player.text("charUuid")
    return if (view.master && player["canOpenSheet"] == JsonPrimitive(true))
        path + "?session=" + view.session.uuid else path
}

@Composable
internal fun MemberIdentity(player: JsonObject, menu: Boolean, compact: Boolean = false) {
    val name = player.participantName()
    val values = player["data"].objectValue()["values"].objectValue()
    val race = values["race"].objectValue().text("name")
    val classes = values["classes"].arrayValue().map { it.objectValue().text("name") }.filter(String::isNotBlank)
    val role=when (val raw=player.text("role")) {
        "player" -> "Игрок"
        "gm" -> "Мастер"
        else -> raw
    }
    val details = listOf(race,classes.joinToString(" / "),role).filter(String::isNotBlank).joinToString(" · ")
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Artwork(player.participantImage(),name,Modifier.size(if (compact) 32.dp else 46.dp),fit=true,character=true)
        Column(Modifier.weight(1f)) {
            ShareTitle(name,fontWeight=FontWeight.Bold,fontSize=if(compact) 14.sp else 16.sp)
            if (!compact && details.isNotBlank()) ShareHint(details)
        }
        if (menu) Icon(painterResource(Res.drawable.lucide_ellipsis),"Действия · "+name,Modifier.size(19.dp),tint=Share.colors.secondary)
    }
}
