package ru.dndshare.preview.sessions

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import ru.dndshare.data.SessionView
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun EncounterHealthBar(row: JsonObject, item: CatalogueItem?, open: (() -> Unit)? = null) {
    EncounterPools(row.npcHealth(item), row.text("position") == "dead", open)
}

@Composable
internal fun ParticipantHealth(desk: EncounterSession, player: JsonObject) {
    val view = desk.view
    if (!view.master || player["canOpenSheet"] != JsonPrimitive(true)) return
    val confirmed = desk.state.confirmedHealth[player.text("charUuid")]?.takeIf { it.first == player }?.second
    MemberVitals(view,player,desk.redRules,desk.defenses,confirmed)
}

@Composable
internal fun rememberRedRules(view: SessionView, players: List<JsonObject>): Request<RedEncounterRules>? {
    if (view.session.systemName != "Cyberpunk" || players.none {
            it["canOpenSheet"] == JsonPrimitive(true) && it["data"].objectValue()["values"].objectValue()["stats"] is JsonObject
        }) return null
    val space = LocalSpace.current
    return rememberRequest(space, view.session.uuid) { space.catalogue.redEncounterRules() }
}

@Composable
internal fun MemberHealth(view: SessionView, player: JsonObject, rules: Request<RedEncounterRules>?, confirmed: HealthPools? = null) {
    val data = player["data"].objectValue()
    val values = data["values"].objectValue()
    val nav = LocalNav.current
    val editable = view.master && player["canOpenSheet"] == JsonPrimitive(true)
    if (view.session.systemName == "Cyberpunk" || data.text("system") == "cyberpunk-red") {
        val health = values["health"] as? JsonObject ?: return
        if (health["current"] == null) return
        if (values["stats"] !is JsonObject || rules == null) {
            val cap = health["max"].number()
            if (cap > 0) EncounterPools(HealthPools(health["current"].number(),cap,0),false,null)
            return
        }
        val open: (() -> Unit)? = if (editable) ({ nav.go(participantSheetAddress(view, player) + "&tab=base") }) else null
        val engine = LocalSheetEngine.current
        val source = rules.value
        val stats = if (source != null) rememberRequest(source, values, engine) { source.modifiers(values, engine) } else null
        val maximum = stats?.value?.maximum
        val current = confirmed?.current ?: health["current"].number()
        val dead = health["dead"] == JsonPrimitive(true)
        if (maximum == null && confirmed == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (open == null) ShareHint("Здоровье · $current")
                else ShareTextButton(open) { Text("Здоровье · $current") }
                if (rules.failure != null || stats?.failure != null)
                    ShareTextButton({ if (source == null) rules.retry() else stats?.retry() }) { Text("Повторить") }
            }
        } else {
            val pools = confirmed ?: HealthPools(current, requireNotNull(maximum), 0)
            EncounterPools(pools, dead, open) {
                if (!dead && current <= 0) Text("Проверка смерти · d10", Modifier.weight(2f), color = Share.colors.secondary)
            }
        }
        return
    }
    val hp = values["hp"] as? JsonObject ?: return
    val maximum = player["hpMaximum"]?.jsonPrimitive?.intOrNull
        ?: CharacterSheet("DND5", 0, data, 0).hpMaximum()
    if (maximum <= 0 || hp["current"] == null) return
    val pools = confirmed
        ?: HealthPools(hp["current"].number(), maximum, hp["temp"].number())
    val open: (() -> Unit)? = if (editable) ({ nav.go(participantSheetAddress(view, player) + "&tab=health") }) else null
    EncounterPools(pools, false, open) {
        if (pools.current <= 0) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(painterResource(Res.drawable.lucide_circle_check), "Успехи", Modifier.size(16.dp), tint = Share.colors.success)
                Text(hp["ds_success"].number().toString())
                Spacer(Modifier.width(2.dp))
                Icon(painterResource(Res.drawable.lucide_x), "Провалы", Modifier.size(16.dp), tint = Share.colors.danger)
                Text(hp["ds_failure"].number().toString())
            }
        }
    }
}

@Composable
internal fun EncounterPools(hp: HealthPools?, dead: Boolean, open: (() -> Unit)?, saves: @Composable RowScope.() -> Unit = {}) {
    val fraction = if (hp == null || dead) 0f else (hp.current.toFloat() / hp.maximum).coerceIn(0f, 1f)
    val tint = when {
        fraction > .5f -> Share.colors.success
        fraction > .25f -> Share.colors.warning
        else -> Share.colors.danger
    }
    val shape = MaterialTheme.shapes.small
    val interactive = if (open == null) Modifier else Modifier.clip(shape)
        .clickable(onClickLabel = "Изменить хиты", onClick = open)
    Row(Modifier.fillMaxWidth().then(interactive).heightIn(min = 40.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (hp == null) {
            ShareHint("Указать максимум хитов")
            return@Row
        }
        Box(Modifier.weight(1f).height(8.dp).clip(shape).background(Share.colors.background)) {
            val shield = (hp.temporary.toFloat() / hp.maximum).coerceIn(0f, 1f - fraction)
            if (!dead && shield > 0) Box(Modifier.fillMaxHeight().fillMaxWidth(fraction + shield).background(Share.colors.info))
            if (fraction > 0) Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(tint))
        }
        saves()
        Text(if (dead) "Выбыл" else "${hp.current} / ${hp.maximum}", color = tint, fontWeight = FontWeight.Bold)
        if (!dead && hp.temporary > 0) Text("+${hp.temporary}", color = Share.colors.info)
    }
}

private enum class HealthMode { Calculate, Edit, Revive }

/** The active editor belongs to the session, not a row that can leave the viewport. */
@Composable
internal fun NpcHealthEditor(desk:EncounterSession,focus:NpcHealthFocus) {
    val uid=focus.uid
    val board=desk.board ?: return
    val row=board.rows.singleOrNull { it.text("uid")==uid && it.text("type")=="npc" }
    val close={ desk.state.healthFocus=null }
    if (row==null) {
        LaunchedEffect(uid) { close() }
        return
    }
    val id=row["itemId"].referenceId()
    val repo=LocalSpace.current.catalogue
    val cached=focus.item?.takeIf { it.id==id }
    val source=if (id==null || cached!=null) null else rememberRequest(repo,id) { repo.sheetItems(setOf(id))[id] }
    val item=cached ?: source?.value
    val name=row["override"].objectValue().text("name").ifBlank { item?.name ?: row.text("name").ifBlank { "Существо" } }
    EncounterHealthDialog(row,item,name,board,desk,close) { desk.apply(it) }
}

@Composable
private fun EncounterHealthDialog(
    row: JsonObject, item: CatalogueItem?, name: String, board: EncounterBoard,
    desk: EncounterSession, close: () -> Unit, save: (EncounterBoard) -> Unit,
) {
    val enabled = desk.ready
    val red = desk.view.session.systemName=="Cyberpunk"
    val hp = row.npcHealth(item)
    val dead = row.text("position") == "dead"
    val id = row.text("uid")
    val notices = LocalNotices.current
    val formula = row.npcFormula(item)
    var invalidFormula by remember(formula) { mutableStateOf(false) }
    var mode by remember(dead, hp == null) { mutableStateOf(when {
        hp == null -> HealthMode.Edit
        dead -> HealthMode.Revive
        else -> HealthMode.Calculate
    }) }
    val revive = mode == HealthMode.Revive
    val form = mode != HealthMode.Calculate
    val original = remember(mode) { row }
    val stale = form && original != row
    var value by remember(mode) { mutableStateOf(if (revive) "1" else if (dead) "0" else row.text("hpCurrent").ifBlank { hp?.current?.toString() ?: "0" }) }
    var maximum by remember(mode) { mutableStateOf(hp?.maximum?.toString().orEmpty()) }
    var temp by remember(mode) { mutableStateOf(row.text("hpTemp").ifBlank { "0" }) }
    val keyboard = KeyboardOptions(keyboardType = KeyboardType.Number)
    val draft = HealthPools(value.toIntOrNull() ?: -1, maximum.toIntOrNull() ?: -1, temp.toIntOrNull() ?: -1)
    val valid = draft.maximum in 1..1_000_000 && draft.current in (if (revive) 1 else 0)..draft.maximum &&
        draft.temporary in 0..1_000_000
    FormDialog(onDismissRequest = close, scrollable = true, title = { ShareHeading(name) },
        confirmButton = {
            if (form) ShareButton({
                save(if (revive) board.reviveNpc(id, original, draft.current, item)
                    else board.editHealth(id, original, draft))
                close()
            }, enabled = enabled && valid && !stale) { Text(if (revive) "Воскресить" else "Сохранить") }
            else ShareTextButton(close) { Text("Закрыть") }
        },
        dismissButton = {
            if (form) ShareTextButton({
                if (dead || hp == null) close() else mode = HealthMode.Calculate
            }) { Text("Отмена") }
        },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                desk.DamageFeedback()
                if (hp != null) EncounterHealthBar(row, item)
                if (stale) ShareHint("Данные существа изменились. Откройте окно заново.")
                if (form) {
                    if (revive) ShareHint("После возвращения от 1 до ${hp?.maximum} хитов.")
                    if (!dead || revive) ShareLabeledField(value, { value = it.filter(Char::isDigit).take(7) }, "Текущие хиты", keyboardOptions = keyboard)
                    if (!revive) {
                        ShareLabeledField(maximum, { maximum = it.filter(Char::isDigit).take(7) }, "Максимум хитов", keyboardOptions = keyboard)
                        if (!red) ShareLabeledField(temp, { temp = it.filter(Char::isDigit).take(7) }, "Временные хиты", keyboardOptions = keyboard)
                    }
                    if (!valid) ShareHint("Проверьте значения. Текущие хиты не могут превышать максимум.")
                } else if (hp != null) {
                    if (hp.current == 0) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ShareSecondaryButton({ mode = HealthMode.Revive }, enabled = enabled) { Text("Воскресить") }
                        ShareTextButton({
                            save(board.move(setOf(id), "dead") { error("Не требуется инициатива") })
                            close()
                        }, enabled = enabled) { Text("Отметить погибшим") }
                    }
                    if (red) RedNpcCalculator(desk,row,hp,enabled) { amount ->
                        save(board.applyHealth(id,hp,HealthOperation.Heal,amount,item))
                    } else HealthCalculator(hp, enabled, damageLimit = 100000) { operation, amount, clear ->
                        if (operation == HealthOperation.Damage) desk.damageNpc(row, amount)
                        else save(board.applyHealth(id, hp, operation, amount, item))
                        clear()
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ShareTextButton({ mode = HealthMode.Edit }, enabled = enabled) { Text("Изменить значения") }
                        if (formula.isNotBlank()) ShareTextButton({
                            val result = rollNpcHealth(formula)
                            invalidFormula = result == null
                            if (result != null) {
                                save(board.rerollHealth(id, row, result))
                                notices.roll("Хиты · $name", result)
                            }
                        }, enabled = enabled) { Text("Перебросить · $formula") }
                    }
                    if (invalidFormula) ShareHint("Проверьте формулу хитов в бестиарии.")
                }
            }
        })
}
