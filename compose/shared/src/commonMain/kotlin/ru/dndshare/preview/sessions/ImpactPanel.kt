package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.rotate
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

private val defenses = mapOf(
    "immunity" to "иммунитет", "resistance" to "сопротивление", "vulnerability" to "уязвимость",
    "resistance_vulnerability" to "сопротивление и уязвимость",
)

private fun JsonObject.pools(): HealthPools? {
    val max = this["max"].number()
    if (max <= 0 || this["current"] == null) return null
    return HealthPools(this["current"].number(), max, this["temp"].number().coerceAtLeast(0))
}

@Composable
private fun TargetTitle(target: JsonObject, large: Boolean, badge:@Composable ()->Unit={}) {
    val name = target.text("name").ifBlank { target.text("charUuid").ifBlank { target.text("npcUid") } }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        TargetPortrait(target,if (large) 42.dp else 34.dp)
        Text(name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
        badge()
    }
}

@Composable
internal fun ImpactTarget(target: JsonObject, selected: Boolean?, summary: String, armor:TargetArmor?=null, onClick: (() -> Unit)?) {
    ShareTile(Modifier.fillMaxWidth(), selected = selected == true, onClick = onClick,
        padding = PaddingValues(10.dp), gap = 2.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (selected != null) ShareCheckbox(selected, null)
            Column(Modifier.weight(1f)) {
                TargetTitle(target, true) { armor?.Badge(target) }
                if (summary.isNotBlank()) ShareHint(summary)
                target["hp"].objectValue().pools()?.let { EncounterPools(it, false, null) }
            }
        }
    }
}

@Composable
internal fun ImpactList(rows: List<JsonObject>) {
    if (rows.isEmpty()) return
    val repo = LocalSpace.current.catalogue
    val ids = remember(rows) { rows.flatMap { it["effectsRemoved"].arrayValue().mapNotNull { id -> id.referenceId() } }.toSet() }
    val effects = rememberRequest(repo, ids) { if (ids.isEmpty()) emptyMap() else repo.itemsByIds(ids) }
    for (row in rows) ImpactCard(row, effects.value.orEmpty())
}

@Composable
internal fun ImpactCard(row: JsonObject, items: Map<Long, CatalogueItem> = emptyMap(), history: Boolean = false) {
    val before = row["before"].objectValue()
    val after = row["after"].objectValue()
    val total = row["total"].number()
    val absorbed = row["absorbed"].number()
    val removed = row["effectsRemoved"].arrayValue().mapNotNull { it.referenceId() }
    val healing = after["current"].number() - before["current"].number()
    val temporary = after["temp"].number() - before["temp"].number()
    val red=redImpactSummary(row)
    val amount = when {
        red!=null -> if (red.damage>0) "Потеря HP · "+red.damage else "HP без изменений"
        total > 0 -> "Урон $total"
        healing > 0 -> "Лечение +$healing"
        temporary > 0 -> "Временные хиты +$temporary"
        total < 0 -> "Хиты +" + (-total)
        row["effects"].arrayValue().isNotEmpty() -> "Эффект применён"
        removed.isNotEmpty() -> "Эффект снят"
        else -> "Без урона"
    }
    val target = row["target"].objectValue()
    val damage = row["damage"].arrayValue().map { it.objectValue() }.filterNot {
        it.text("defense").isBlank() && it.text("label") in setOf("", "Урон") && it["applied"].number() == total
    }
    val delta: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(amount, fontWeight = FontWeight.Bold, color = when {
                total > 0 -> Share.colors.danger
                total < 0 -> Share.colors.success
                else -> Share.colors.secondary
            })
            if ("current" in before && "current" in after) {
                Text(before.text("current"))
                Icon(painterResource(Res.drawable.lucide_arrow_left), "Стало", Modifier.size(16.dp).rotate(180f))
                Text(after.text("current"), fontWeight = FontWeight.Bold)
            }
        }
    }
    if (red==null && !history && target.isEmpty() && damage.isEmpty() && after.pools() == null && absorbed == 0 &&
        row["effects"].arrayValue().isEmpty() && removed.isEmpty()) {
        delta()
        return
    }
    ShareTile(Modifier.fillMaxWidth(), color = Share.colors.header, padding = PaddingValues(12.dp), gap = 6.dp) {
        if (history) {
            Text(row.text("action").ifBlank { "Изменение состояния" }, fontWeight = FontWeight.SemiBold)
            val stamp = row.text("createdAt")
            if (stamp.isNotBlank()) ShareHint(stamp.take(19).replace('T', ' ') + if (stamp.endsWith("Z")) " UTC" else "")
        } else if (target.isNotEmpty()) TargetTitle(target, false)
        val outcome = when (row.text("outcome")) { "success" -> "Успех"; "failure" -> "Провал"; else -> "" }
        if (outcome.isNotEmpty()) ShareHint(outcome)
        delta()
        after.pools()?.let { EncounterPools(it, false, null) }
        if (red!=null) {
            Text(red.armor,color=Share.colors.info,fontWeight=FontWeight.Bold)
            if (red.notes.isNotBlank()) ShareHint(red.notes)
        } else if (absorbed > 0) Text("Временные хиты поглотили $absorbed", color = Share.colors.info)
        if (red==null) for (part in damage) {
            val defense = defenses[part.text("defense")]
            val color = part.text("color").removePrefix("#").takeIf { it.length == 6 }?.toIntOrNull(16)
            Text(part.text("label").ifBlank { "Урон" } + " · " + part["applied"].number() +
                (defense?.let { " · $it" } ?: ""), color = color?.let { Color(it or 0xff000000.toInt()) } ?: Share.colors.secondary)
        }
        ApplicationSummary(row)
        if (removed.isNotEmpty()) ShareHint("Снято · " + removed.joinToString { items[it]?.name ?: "#$it" })
    }
}

@Composable
internal fun ImpactDialogs(desk: EncounterSession) {
    val state = desk.state
    val space = LocalSpace.current
    state.damageSetup?.let { ids -> DamageDialog(desk, ids) { state.damageSetup = null } }
    val uid = state.historyUid
    val summary=state.impactSummary
    if (uid == null && summary==null) return
    val close = { state.historyUid = null; state.impactSummary = null }
    val request = rememberRequest(space, desk.view.session.uuid, uid, summary) {
        val rows = if (uid == null) requireNotNull(summary).rows else {
            val row = space.encounters.load(desk.view).board.rows.singleOrNull { it.text("uid") == uid && it.text("type") == "npc" }
                ?: throw Problem(404, "Существо больше не участвует в сессии.")
            row["impactHistory"].arrayValue().filterIsInstance<JsonObject>().asReversed()
        }
        rows
    }
    FormDialog(onDismissRequest = close, title = { ShareHeading(if (uid == null) "Результат урона" else "История урона и эффектов") },
        confirmButton = { ShareTextButton(close) { Text("Закрыть") } }, text = {
            Loaded(request) { rows ->
                if (rows.isEmpty()) ShareHint("У существа пока нет изменений хитов и эффектов.")
                val ids = remember(rows) { rows.flatMap { it["effectsRemoved"].arrayValue().mapNotNull { id -> id.referenceId() } }.toSet() }
                val items = rememberRequest(space, ids) { if (ids.isEmpty()) emptyMap() else space.catalogue.itemsByIds(ids) }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 550.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (uid==null && summary?.replayed==true) item {
                        ShareHint("Хиты и броня на момент удара. Текущие значения — в списке участников.")
                    }
                    items(rows) { row -> ImpactCard(row, items.value.orEmpty(), history = uid != null) }
                }
            }
        })
}

@Composable
private fun DamageDialog(desk: EncounterSession, ids: Set<String>, close: () -> Unit) {
    val api = LocalSpace.current.impacts
    val red = desk.view.session.systemName == "Cyberpunk"
    val actors = desk.board?.rows.orEmpty().filter { it.text("uid") in ids && it.text("position") != "dead" }
    val request = rememberRequest(api, ids, actors) {
        if (actors.size != ids.size) throw Problem(409, "Состав изменился. Выберите участников заново.")
        api.targets(desk.view, actors)
    }
    var excluded by remember(ids) { mutableStateOf(emptySet<String>()) }
    val selected = request.value.orEmpty().filter { sequenceTargetKey(it) !in excluded }
    var location by remember { mutableStateOf("body") }
    var armor by remember { mutableStateOf("full") }
    var critical by remember { mutableStateOf(false) }
    var nonlethal by remember { mutableStateOf(false) }
    var wear by remember { mutableIntStateOf(1) }
    FormDialog(onDismissRequest = close, scrollable = true, title = { ShareHeading("Урон · " + selected.size) },
        confirmButton = { ShareTextButton(close) { Text("Отмена") } }, text = {
            Loaded(request) { targets ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val armorValues=rememberTargetArmor(desk.view,targets)
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 185.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(targets, key = { requireNotNull(sequenceTargetKey(it)) }) { target ->
                            val key = requireNotNull(sequenceTargetKey(target))
                            ImpactTarget(target, key !in excluded, "",armorValues) {
                                excluded = if (key in excluded) excluded - key else excluded + key
                            }
                        }
                    }
                    if (red) {
                        ChooseRow("Попадание", listOf("body" to "Тело", "head" to "Голова"), listOf(location)) { location = it }
                        ChooseRow("Броня", listOf("full" to "Полная", "half" to "Половина", "ignore" to "Игнорировать"), listOf(armor)) { armor = it }
                        if (armor!="ignore" && !nonlethal) Counter("Износ при пробитии",wear,0..10) { wear=it }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ShareChip(critical, { critical = !critical; if(critical) nonlethal=false }) { Text("Критическое") }
                            ShareChip(nonlethal, { nonlethal = !nonlethal; if(nonlethal) critical=false }) { Text("Нелетальный") }
                        }
                    }
                    if (selected.size > 50) ShareHint("Можно выбрать до 50 целей.")
                    SheetCalculator(desk.ready && selected.size in 1..50 && !request.loading, 100000L) { value, _ ->
                        CalculatorAction("Нанести урон", Share.colors.danger, value?.let { "$it · каждому" }, value != null && value > 0) {
                            val options = if (red) buildJsonObject {
                                put("location", location); put("armorMode", armor)
                                put("critical", critical); put("nonlethal", nonlethal); put("ablation",wear)
                            } else null
                            desk.damage(selected, requireNotNull(value).toInt(), options)
                            close()
                        }
                    }
                }
            }
        })
}
