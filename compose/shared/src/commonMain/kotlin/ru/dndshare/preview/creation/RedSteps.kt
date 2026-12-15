package ru.dndshare.preview.creation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*
import kotlin.random.Random

@Composable
internal fun RedRole(core: RedCore, draft: RedDraft, change: (RedDraft) -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(true) }
    val nav = LocalNav.current
    if (choosing) {
        ShareTextButton({ nav.picker = true }) { Text("Другая система") }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns=when { maxWidth>=960.dp -> 4; maxWidth>=730.dp -> 3; maxWidth>=500.dp -> 2; else -> 1 }
            Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                for (line in core.roles.chunked(columns)) {
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        for(role in line) {
                            val key=role.text("key")
                            val name=role.text("name")
                            val selected=key==draft.role
                            ShareTile(Modifier.weight(1f).fillMaxHeight(),selected=selected,padding=PaddingValues(0.dp),
                                onClick={
                                    if(!selected) change(draft.role(key))
                                    choosing=false
                                }) {
                                Box(Modifier.fillMaxWidth().height(100.dp).background(Brush.verticalGradient(
                                    listOf(Share.colors.highlight.copy(alpha=.20f),Share.colors.raised.copy(alpha=.05f))
                                )),contentAlignment=Alignment.Center) {
                                    Text(name.take(1),color=Share.colors.highlight,style=MaterialTheme.typography.displayLarge,fontSize=46.sp)
                                    if (selected) Text("✓ Выбрано",Modifier.align(Alignment.TopStart).padding(10.dp),
                                        color=Share.colors.highlight,style=MaterialTheme.typography.labelSmall)
                                }
                                Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                    Display(name,23f)
                                    Text(role.text("description"),color=Share.colors.secondary,fontSize=13.sp,lineHeight=18.sp,
                                        maxLines=3,overflow=TextOverflow.Ellipsis)
                                }
                            }
                        }
                        repeat(columns-line.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        return
    }
    val role = core.template(draft)
    ShareTextButton({ choosing = true }) { Text("Все роли") }
    ShareHeading(role.text("name"))
    ShareHint(role.text("description"))
    val choices = core.roleChoices(draft)
    val costs = roleCosts(draft.role)
    val remaining = (if (draft.role == "tech") 8 else 4) - costs.entries.sumOf { (key,cost) -> choices[key].number() * cost }
    if (costs.isNotEmpty()) ShareHint("Осталось очков роли · $remaining")
    for ((key, cost) in costs) {
        val n = choices[key].number()
        val maximum = (n + remaining / cost).coerceIn(0, if (key == "fumbleRecovery") 1 else 4)
        Counter(redRoleLabels.getValue(key) + if (cost > 1) " · ×$cost" else "", n, 0..maximum) { points ->
            val updates = choices.toMutableMap()
            updates[key] = JsonPrimitive(points)
            if (key == "pharmaceuticals") updates["knownRecipes"] = JsonArray(choices["knownRecipes"].arrayValue().take(points))
            change(draft.copy(roleChoices = JsonObject(updates)))
        }
    }
}

@Composable
internal fun LifePath(core: RedCore, draft: RedDraft, change: (RedDraft) -> Unit) {
    ShareLabeledField(draft.language, { change(draft.copy(language = it)) }, "Родной язык", hint = "ранг 4")
    ShareLabeledField(draft.home, { change(draft.copy(home = it)) }, "Родной район")
    for ((role, list) in listOf(false to core.data["lifepath"], true to core.template(draft)["life"])) {
        ShareHeading(if (role) "История роли" else "Происхождение")
        for (pair in list.arrayValue().filterIsInstance<JsonArray>()) {
            val key = pair[0].jsonPrimitive.content
            val label = pair[1].jsonPrimitive.content
            val old = if (role) draft.roleLife else draft.life
            ShareLabeledField(old[key].orEmpty(), {
                val updated = old + (key to it.take(1000))
                change(if (role) draft.copy(roleLife = updated) else draft.copy(life = updated))
            }, label)
        }
    }
}

@Composable
internal fun RedAttributes(core: RedCore, draft: RedDraft, change: (RedDraft) -> Unit) {
    val scores = core.attributes(draft)
    val spent = scores.values.sum()
    if (draft.method == "complete") {
        ShareValueRow("Очки характеристик", "$spent / ${core.statBudget}", filled = true)
    } else {
        ShareButton({
            change(draft.copy(rolls = List(if (draft.method == "streetrat") 1 else core.stats.size) { Random.nextInt(1,11) }))
        }) { Text(if (draft.rolls.isEmpty()) "Бросить кубики" else "Перебросить") }
        if (draft.rolls.isEmpty()) { ShareHint("Сначала сделайте бросок для таблицы роли."); return }
        ShareHint("Результаты · " + draft.rolls.joinToString(" · "))
    }
    for (row in core.stats) {
        val key = row.text("key")
        val n = scores.getValue(key)
        val label = row.text("name") + " · $key"
        if (draft.method == "complete") {
            val limit = (core.statBudget - spent + n).coerceIn(core.minStat, core.maxStat)
            Counter(label, n, core.minStat..limit) { change(draft.copy(stats = draft.stats + (key to it))) }
        } else ShareValueRow(label, n.toString(), filled = true)
    }
}

@Composable
internal fun RedSkills(core: RedCore, draft: RedDraft, change: (RedDraft) -> Unit) {
    val ranks = core.ranks(draft)
    val minimums = core.minimums(draft)
    val spent = core.skillCost(ranks)
    var query by rememberSaveable { mutableStateOf("") }
    if (draft.method != "streetrat") ShareValueRow("Очки навыков", "$spent / ${core.skillBudget}", filled = true)
    ShareHint("Родной язык · " + draft.language + " · 4")
    SearchField(query, "Название навыка") { query = it }
    for ((group, label) in core.data["groups"].objectValue()) {
        val rows = core.skills.filter { it.text("groupKey") == group && it.text("key") in ranks &&
            it.text("name").contains(query.trim(), true) }
        if (rows.isEmpty()) continue
        ShareHeading(label.jsonPrimitive.content)
        for (row in rows) {
            val key = row.text("key")
            val rank = ranks.getValue(key)
            val multiplier = row["costMultiplier"].number(1)
            val name = row.text("name") + if (multiplier == 2) " · ×2" else ""
            if (draft.method == "streetrat") ShareValueRow(name, rank.toString())
            else {
                val min = minimums[key] ?: 0
                val max = (rank + (core.skillBudget - spent) / multiplier).coerceIn(min, core.maxSkill)
                Counter(name, rank, min..max) { change(draft.copy(skills = draft.skills + (key to it))) }
            }
            if (rank > 0 && row.text("specializationKind").isNotBlank()) {
                if (key in setOf("language","local-expert")) ShareHint(core.specialization(draft, key).orEmpty())
                else ShareLabeledField(draft.specializations[key].orEmpty(), {
                    change(draft.copy(specializations = draft.specializations + (key to it)))
                }, "Специализация")
            }
        }
    }
}

@Composable
internal fun RedShop(draft: RedDraft, role: JsonObject, items: List<CatalogueItem>, change: (RedDraft) -> Unit) {
    val byKey = remember(items) { items.associateBy { it.redKey } }
    var budgetError by remember { mutableStateOf("") }
    fun buy(next: RedDraft) {
        runCatching { redBudget(next, byKey) }.onSuccess { change(next); budgetError = "" }
            .onFailure { budgetError = it.message.orEmpty() }
    }
    if (draft.method != "complete") {
        ShareHeading("Комплект роли")
        val choices = role["kit"].arrayValue().map { it.jsonObject }.filter { "choice" in it }
        for (row in choices) {
            val key = row.text("choice")
            val options = row["options"].arrayValue().mapIndexed { i, group ->
                i.toString() to group.arrayValue().joinToString(" + ") {
                    val code = it.jsonObject.text("key")
                    byKey[code]?.name ?: code
                }
            }
            ChooseRow("Вариант комплекта", options, listOf((draft.kit[key] ?: 0).toString())) {
                change(draft.copy(kit = draft.kit + (key to it.toInt())))
            }
        }
        redKit(draft, role).forEach { ShareValueRow(byKey[it.key]?.name ?: it.key, it.count.toString()) }
    }
    val budget = runCatching { redBudget(draft, byKey) }
    budget.getOrNull()?.let {
        ShareValueRow("Остаток", "${it.general} €$", filled = true)
        if (draft.method == "complete") ShareValueRow("Одежда", "${it.fashion} €$", filled = true)
    }
    budget.exceptionOrNull()?.let { ShareHint(it.message.orEmpty()) }
    if (budgetError.isNotBlank()) Text(budgetError, color = Share.colors.danger)
    fun update(key: String, fashion: Boolean, count: Int) = buy(draft.purchase(key, count, fashion))
    for (line in draft.cart) {
        Counter(byKey[line.key]?.name ?: line.key, line.count, 0..999) {
            update(line.key, line.pool == "fashion", it)
        }
    }
    for (fashion in if (draft.method == "complete") listOf(false, true) else listOf(false)) {
        val options = remember(items, fashion) {
            items.filter { (!fashion || it.fashion) && it.facts.text("price").toDoubleOrNull() != null }
                .map { it.redKey to (it.name + " · " + it.facts.text("price") + " €$") }
        }
        ChooseRow(if (fashion) "Купить за бюджет одежды" else "Купить снаряжение", options, emptyList()) { key ->
            val count = draft.cart.find { it.key == key && (it.pool == "fashion") == fashion }?.count ?: 0
            val bundle = byKey.getValue(key).facts["quantity"].number(1).coerceAtLeast(1)
            if (count + bundle <= 999) update(key, fashion, count + bundle)
        }
    }
}
