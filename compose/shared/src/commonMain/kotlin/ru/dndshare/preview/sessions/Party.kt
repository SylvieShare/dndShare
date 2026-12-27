package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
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
    session: Campaign, close: () -> Unit, add: (CatalogueItem?, String, Int, String, Int, Boolean) -> Unit,
) {
    val space = LocalSpace.current
    var manual by remember { mutableStateOf(session.systemId == null || session.sourceVersionId == null) }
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
                if (session.systemId != null && session.sourceVersionId != null) {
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
                ShareLabeledField(name,{ name = it.take(160) },"Имя")
                if (formula.isNotBlank()) Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("Бросить хиты · $formula", Modifier.weight(1f))
                    ShareSwitch(autoHp, { autoHp = it })
                }
                if (!rolling) ShareLabeledField(hp,{ hp = it.filter(Char::isDigit).take(7) },"Максимум хитов")
                Counter("Количество",count,1..50) { count = it }
                ChooseRow("Сторона",listOf("enemy" to "Противник","ally" to "Союзник","neutral" to "Нейтральный"),
                    listOf(side)) { side = it }
            }
        },
        confirmButton = { ShareButton({ add(selected.takeUnless { manual }, name, if (rolling) requireNotNull(selected).initialNpcHp() else hp.toInt(), side, count, rolling) },
            enabled = name.isNotBlank() && (rolling || (hp.toIntOrNull() ?: 0) in 1..1_000_000) && (manual || selected != null)) { Text("Добавить") } },
        dismissButton = { ShareTextButton(close) { Text("Отмена") } },
    )
}

@Composable
internal fun PartyMembers(view: SessionView, players: List<JsonObject>, refresh: () -> Unit) {
    val repo = LocalSpace.current.sessions
    val nav = LocalNav.current
    val action = rememberAction()
    var confirming by remember { mutableStateOf<JsonObject?>(null) }
    ShareHeading("Участники · " + players.size)
    val ids = players.mapNotNull { it["charId"].referenceId() }
    val palette = listOf("#7c5cff" to "Фиолетовый", "#5c95e8" to "Синий", "#4caf6e" to "Зелёный",
        "#efb858" to "Янтарный", "#df586b" to "Красный", "" to "Без метки")
    players.forEachIndexed { index, player ->
        val id = player["charId"].referenceId() ?: return@forEachIndexed
        var expanded by remember(id) { mutableStateOf(false) }
        val canOpen=player["canOpenSheet"] == JsonPrimitive(true)
        ShareTile(Modifier.fillMaxWidth(), onClick = if(view.master || canOpen) ({ expanded=true }) else null) {
            ShareValueRow(player.participantName(), player.text("role") + if (view.master || canOpen) "   …" else "")
        }
        if (expanded) ActionMenu({ expanded=false },title={ ShareHeading(player.participantName()) }) {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                if (canOpen) ShareTextButton({
                    expanded=false
                    nav.go(participantSheetAddress(view, player))
                }) { Text("Открыть лист") }
                if (view.master) {
                    ChooseRow("Метка",palette,listOf(player.text("color"))) {
                        action.run { repo.participantColor(view,id,it.ifBlank { null }); refresh() }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((delta,title) in listOf(-1 to "Выше", 1 to "Ниже")) ShareTextButton({
                            expanded=false
                            val next = ids.toMutableList()
                            next.add(index + delta, next.removeAt(index))
                            action.run { repo.reorder(view,next); refresh() }
                        }, enabled = !action.busy && ids.size == players.size && index + delta in ids.indices) { Text(title) }
                        ShareTextButton({ expanded=false; confirming = player }, enabled = !action.busy) { Text("Исключить") }
                    }
                }
            }
        }
    }
    if (!view.master) ShareSecondaryButton({ confirming = JsonObject(emptyMap()) }) { Text("Покинуть сессию") }
    Feedback(action)
    confirming?.let { row ->
        ShareDialog(onDismissRequest = { confirming = null },
            title = { ShareHeading(if (view.master) "Исключить участника?" else "Покинуть сессию?") },
            text = { Text(if (view.master) row.participantName() + " потеряет доступ к этой сессии." else "Ваш лист останется в списке персонажей.") },
            confirmButton = { ShareButton({
                action.run {
                    if (view.master) {
                        repo.kick(view, requireNotNull(row["charId"].referenceId()))
                        refresh()
                    } else { repo.leave(view); nav.go("/sessions") }
                    confirming = null
                }
            }, destructive = true, busy = action.busy) { Text(if (view.master) "Исключить" else "Выйти") } },
            dismissButton = { ShareTextButton({ confirming = null }) { Text("Отмена") } })
    }
}

internal fun participantSheetAddress(view: SessionView, player: JsonObject): String {
    val path = "/char/" + player.text("charUuid")
    return if (view.master && player["canOpenSheet"] == JsonPrimitive(true))
        path + "?session=" + view.session.uuid else path
}
