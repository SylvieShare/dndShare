package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*
import ru.dndshare.client.red.redConditions
import ru.dndshare.data.SessionView
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun NpcConditionPicker(desk: EncounterSession, original: JsonObject) {
    val session = desk.view.session
    val uid = original.text("uid")
    val board = desk.board
    val current = board?.rows?.singleOrNull { it.text("uid") == uid }
    val fresh = current != null && current["states"] == original["states"]
    val close = { desk.state.conditionTarget = null }
    val context = GameContext(session.systemId ?: 0, session.systemName.orEmpty(),
        session.sourceVersionId ?: 0, session.rulesVersion.orEmpty())
    ConditionPicker(context, original.conditionIds(), fresh && desk.ready, close, { count ->
        ShareHeading(if (fresh) "Состояния · $count" else "Состав изменился. Откройте заново.")
    }) { selected, _ ->
        desk.apply(requireNotNull(board).setConditions(uid, original["states"], selected))
        close()
    }
}

@Composable
internal fun ParticipantStatuses(
    view: SessionView, player: JsonObject, items: Map<Long, CatalogueItem>, edit: (RosterStatusFocus) -> Unit,
) {
    if (!view.master || player["canOpenSheet"] != JsonPrimitive(true) || player.text("charUuid").isBlank()) return
    val values = player["data"].objectValue()["values"].objectValue()
    val nav = LocalNav.current
    val sheet = participantSheetAddress(view, player)
    if (view.session.systemName == "Cyberpunk") {
        val conditions = values["health"].objectValue()["conditions"].arrayValue()
            .map { it.objectValue().text("key") }.filter { it in redConditions }.distinct()
        if (conditions.isEmpty()) return
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (id in conditions) ShareChip(false, { nav.go(sheet + "&tab=combat") }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    redCombatIcon(id)?.let { Icon(painterResource(it), null, Modifier.size(16.dp)) }
                    Text(redConditions.getValue(id))
                }
            }
        }
        return
    }
    val instances = values["states"].arrayValue().filterIsInstance<JsonObject>()
    if (values.dndConditionCount() == 0) return
    val uidCounts = remember(instances) { instances.groupingBy { it.text("uid") }.eachCount() }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (instance in instances) {
            val effect = instance["effect_id"].referenceId() ?: continue
            StatusBadge(items[effect], effect, instance) {
                val uid = instance.text("uid")
                if (uid.isNotBlank() && uidCounts[uid] == 1) edit(RosterStatusFocus.Effect(player.text("charUuid"), instance))
                else nav.go(sheet + "&tab=states")
            }
        }
    }
    val edition = player.text("sourceVersion").ifBlank { view.session.rulesVersion.orEmpty() }
    DndConditionChips(values,edition,showInactive = false) { kind ->
        edit(RosterStatusFocus.Condition(player.text("charUuid"),kind,values[kind.field]))
    }
}

@Composable
internal fun EncounterStatuses(desk: EncounterSession, row: JsonObject, participant: JsonObject?,
                              items: Map<Long, CatalogueItem>, edit: (RosterStatusFocus) -> Unit) {
    if (row.text("type") != "npc") {
        if (participant != null) ParticipantStatuses(desk.view, participant, items, edit)
        return
    }
    if (desk.view.session.systemName == "Cyberpunk") return
    val manual = row.conditionIds()
    val instances = row["effectInstances"].arrayValue()
    if (manual.isEmpty() && instances.isEmpty()) return
    val id = row.text("uid")
    val nav = LocalNav.current
    val board = desk.board ?: return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (effect in manual) key("manual", id, effect) {
            var menu by remember { mutableStateOf(false) }
            val item = items[effect]
            StatusBadge(item, effect, null) { menu = true }
            if (menu) ShareActionMenu({ menu = false }, anchor = ShareMenuAnchor.Pointer) {
                ShareActionItem("Открыть описание", icon = { Icon(painterResource(Res.drawable.lucide_book_open),null) }) {
                    menu = false
                    nav.go(itemAddress(effect, desk.view.session.sourceVersionId))
                }
                ShareActionItem("Снять состояние", enabled = desk.ready, danger = true,
                    icon = { Icon(painterResource(Res.drawable.lucide_x), null) }) {
                    menu = false
                    desk.apply(board.setConditions(id, row["states"], manual - effect))
                }
            }
        }
        val uidCounts = remember(instances) { instances.groupingBy { it.objectValue().text("uid") }.eachCount() }
        for ((index, raw) in instances.withIndex()) {
            val value = raw.objectValue()
            val effect = value["effect_id"].referenceId() ?: continue
            val item = items[effect]
            val uid = value.text("uid")
            key("instance", id, uid, index) {
                var editing by remember { mutableStateOf<JsonObject?>(null) }
                StatusBadge(item, effect, value) {
                    if (uid.isNotBlank() && uidCounts[uid] == 1) editing = value
                    else nav.go(itemAddress(effect, desk.view.session.sourceVersionId))
                }
                editing?.let { before ->
                    EffectEditor(item?.name ?: "Эффект №$effect", before, item, desk.view.session.sourceVersionId,
                        desk.ready && value == before, { editing = null }, actions = { enabled ->
                            if (item != null && value == before && before["external_only"] != JsonPrimitive(true) &&
                                (item.data["repeat_save"] is JsonObject || item.data["ongoing_damage"] is JsonObject)) {
                                val target = remember(row,before,items) { NpcEffectTarget(row,before,items) }
                                val available = listOfNotNull(row["itemId"].referenceId(),item.data["on_end_effect"].referenceId())
                                    .all { it in items }
                                if (!available) ShareHint("Для броска нужны данные существа и связанных эффектов.")
                                StatusActions(target.mechanic,enabled && available, { action,_,accepted ->
                                    desk.effectRoll(target,target.mechanic.bind(action,accepted))
                                    editing = null
                                }, { dc ->
                                    desk.apply(target.setDifficulty(board,dc))
                                    editing = null
                                }) {
                                    desk.effectRoll(target,target.mechanic.bind("damage"))
                                    editing = null
                                }
                            }
                        }) { updated ->
                        desk.apply(board.editNpcEffect(id, before, updated))
                        editing = null
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusBadge(item: CatalogueItem?, id: Long, instance: JsonObject?, open: () -> Unit) {
    val title = item?.name ?: "Состояние №$id"
    val level = instance?.effectLevel(item) ?: 0
    val tint = when (item?.data?.text("polarity")) {
        "positive" -> Share.colors.success
        "negative" -> Share.colors.danger
        else -> Share.colors.highlight
    }
    ShareTile(Modifier.widthIn(max = 240.dp), onClick = open, color = tint.copy(alpha = .09f),
        padding = PaddingValues(horizontal = 8.dp, vertical = 5.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            if (item?.iconImageUrl != null) HandbookArtwork(item.iconImageUrl, title, Modifier.size(46.dp))
            else Icon(painterResource(Res.drawable.lucide_activity), null, Modifier.size(24.dp), tint = tint)
            Column(Modifier.weight(1f, fill = false)) {
                Text(title + if (level > 1) " ×$level" else "", fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp, lineHeight = 16.sp, color = tint)
                if (instance != null) {
                    Text(statusDurationLabel(instance["duration"]), fontSize = 11.sp, lineHeight = 14.sp,
                        color = Share.colors.secondary)
                    if (instance["concentration"] == JsonPrimitive(true)) ShareHint("Концентрация")
                }
            }
        }
    }
}
