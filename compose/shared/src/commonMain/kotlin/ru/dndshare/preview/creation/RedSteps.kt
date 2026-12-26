package ru.dndshare.preview.creation

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.sp
import androidx.compose.material3.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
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
internal fun RedRole(core: RedCore, draft: RedDraft, items: List<CatalogueItem>, change: (RedDraft) -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(true) }
    val nav = LocalNav.current
    val cards = remember(core, items) {
        val art = items.filter { it.redKind == "role" }.associateBy { it.redKey }
        core.roles.map { role ->
            val key = role.text("key")
            val item = art["role-$key"]
            WizardCard(key, role.text("name"), item?.coverImageUrl, role.text("description"), icon = item?.iconImageUrl)
        }
    }
    val scroll = LocalWizardScroll.current
    var offset by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(choosing) { scroll.scrollTo(if (choosing) offset else 0) }
    if (choosing) {
        ShareTextButton({ nav.picker = true }) { Text("Другая система") }
        WizardGallery(cards, draft.role, panoramic = true) {
            offset = scroll.value
            if (it != draft.role) change(draft.role(it))
            choosing = false
        }
        return
    }
    ShareTextButton({ choosing = true }) { Text("‹  К выбору роли") }
    val card = cards.first { it.key == draft.role }
    WizardCover(card, true, Modifier.widthIn(max = 620.dp).fillMaxWidth(), 2.8f)
    WizardPanel("О роли") {
        Text(core.template(draft).text("overview").ifBlank { card.summary }, color = Share.colors.secondary)
    }
    val choices = core.roleChoices(draft)
    val costs = roleCosts(draft.role)
    val remaining = core.roleBudget(draft) - costs.entries.sumOf { (key,cost) -> choices[key].number() * cost }
    if (costs.isNotEmpty()) WizardPanel("Специальности роли") {
        ShareHint("Осталось очков · " + remaining + " из " + core.roleBudget(draft))
        for ((key, cost) in costs) {
            val n = choices[key].number()
            val maximum = (n + remaining / cost).coerceIn(0, core.roleLimit(key))
            Counter(redRoleLabels.getValue(key) + if (cost > 1) " · ×$cost" else "", n, 0..maximum) { points ->
                change(core.updateRolePoints(draft, key, points))
            }
        }
    }
    if ("pharmaceuticals" in costs) {
        val known = choices["knownRecipes"].arrayValue()
        val limit = choices["pharmaceuticals"].number()
        WizardPanel("Рецепты · " + known.size + " / " + limit) {
            if (limit == 0) ShareHint("Вложите очки в фармацевтику, чтобы выбрать рецепты.")
            val recipes = items.filter { it.redKind == "pharmaceutical" && it.redKey.isNotBlank() && !it.hidden }
            if (recipes.isEmpty()) ShareHint("В справочнике пока нет доступных рецептов.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (recipe in recipes) {
                    val picked = JsonPrimitive(recipe.redKey) in known
                    ShareChip(selected = picked, enabled = picked || known.size < limit,
                        onClick = { change(core.toggleStartingRecipe(draft, recipe)) }) { Text(recipe.name) }
                }
            }
        }
    }
}

@Composable
internal fun LifePath(core: RedCore, draft: RedDraft, change: (RedDraft) -> Unit) {
    WizardPanel("Родной язык и район") {
        ShareLabeledField(draft.language, { change(draft.copy(language = it)) }, "Родной язык", hint = "ранг 4")
        ShareHint("Родной язык даётся с рангом 4 и не расходует очки навыков.")
        ShareLabeledField(draft.home, { change(draft.copy(home = it)) }, "Родной район")
    }
    for ((role, list) in listOf(false to core.data["lifepath"], true to core.template(draft)["life"])) {
        val fields = list.arrayValue().filterIsInstance<JsonArray>()
        if (fields.isEmpty()) continue
        WizardPanel(if (role) "Путь роли" else "Происхождение") {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns = if (maxWidth >= 660.dp) 2 else 1
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (line in fields.chunked(columns)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        for (pair in line) {
                            val field = pair[0].jsonPrimitive.content
                            val label = pair[1].jsonPrimitive.content
                            val old = if (role) draft.roleLife else draft.life
                            Box(Modifier.weight(1f)) {
                                ShareLabeledField(old[field].orEmpty(), {
                                    val updated = old + (field to it.take(1000))
                                    change(if (role) draft.copy(roleLife = updated) else draft.copy(life = updated))
                                }, label)
                            }
                        }
                    }
                }
            }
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
        var table by rememberSaveable { mutableStateOf(false) }
        ShareTextButton({ table = !table }) { Text(if (table) "Скрыть таблицу" else "Таблица характеристик · " + core.template(draft).text("name")) }
        if (table) Column(Modifier.horizontalScroll(rememberScrollState())) {
            Row {
                for (title in listOf("к10") + core.stats.map { it.text("key") })
                    Text(title, Modifier.width(46.dp).padding(4.dp), color = Share.colors.secondary, fontSize = 12.sp)
            }
            core.template(draft)["tables"].arrayValue().forEachIndexed { index, row ->
                Row {
                    Text((index + 1).toString(), Modifier.width(46.dp).padding(4.dp), color = Share.colors.muted)
                    core.stats.forEachIndexed { col, stat ->
                        val picked = draft.rolls.getOrNull(if (draft.method == "streetrat") 0 else col) == index + 1
                        Text(row.objectValue().text(stat.text("key")), Modifier.width(46.dp)
                            .background(if (picked) Share.colors.selection else Share.colors.surface).padding(4.dp),
                            color = if (picked) Share.colors.highlight else Share.colors.text)
                    }
                }
            }
        }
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
            val hint = row.text("description")
            key(key) {
                var open by rememberSaveable { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (hint.isNotBlank()) ShareIconButton({ open = !open }, Modifier.size(36.dp)) {
                        Icon(painterResource(Res.drawable.lucide_info), "Описание · " + name,
                            Modifier.size(17.dp), if (open) Share.colors.highlight else Share.colors.muted)
                    }
                    Box(Modifier.weight(1f)) {
                        val labelWithStat = name + " · " + row.text("statKey")
                        if (draft.method == "streetrat") ShareValueRow(labelWithStat, rank.toString())
                        else {
                            val min = minimums[key] ?: 0
                            val max = (rank + (core.skillBudget - spent) / multiplier).coerceIn(min, core.maxSkill)
                            Counter(labelWithStat, rank, min..max) { change(draft.copy(skills = draft.skills + (key to it))) }
                        }
                    }
                }
                if (open) ShareHint(hint)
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
internal fun RedShop(draft: RedDraft, role: JsonObject, items: List<CatalogueItem>, metadata: HandbookMetadata,
    showCart: Boolean, closeCart: () -> Unit, change: (RedDraft) -> Unit) {
    val byKey = remember(items) { items.associateBy { it.redKey } }
    var budgetError by remember { mutableStateOf("") }
    fun buy(next: RedDraft) {
        if (next.cart.size < draft.cart.size) {
            change(next)
            budgetError = ""
            return
        }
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
    val balance = runCatching { redBudget(draft, byKey) }
    val start = redBudget(draft.copy(cart = emptyList()), byKey)
    val goods = remember(items) { items.filter { it.redShopProduct() } }
    fun euros(value: Double) = value.toString().removeSuffix(".0") + " €$"
    val locations = listOf("" to "Автоматически", "body" to "Тело", "left-eye" to "Левый глаз",
        "right-eye" to "Правый глаз", "flesh-arm-left" to "Левая рука", "flesh-arm-right" to "Правая рука",
        "flesh-leg-left" to "Левая нога", "flesh-leg-right" to "Правая нога")
    ShopWorkspace(showCart, closeCart, ru.dndshare.data.Library(metadata, items.associateBy { it.id }), goods, draft.cart.sumOf { it.count },
        price = { it.facts.text("price") + " €$" }, quantity = { it.facts["quantity"].number(1) },
        canBuy = { balance.getOrNull()?.offer(it) != null },
        buy = { product -> balance.getOrNull()?.offer(product)?.let { buy(draft.copy(cart = draft.cart + it)) } },
        budget = {
            balance.getOrNull()?.let { left ->
                ShareValueRow("Начальная сумма", euros(start.general))
                ShareValueRow("Потрачено", euros(start.general - left.general))
                ShareValueRow("Останется", euros(left.general), filled = true)
                if (start.fashion > 0) {
                    ShareValueRow("Бюджет одежды", euros(start.fashion))
                    ShareValueRow("Осталось на одежду", euros(left.fashion), filled = true)
                }
            }
            balance.exceptionOrNull()?.let { ShareHint(it.message.orEmpty()) }
            if (budgetError.isNotBlank()) Text(budgetError, color = Share.colors.danger)
        },
        cart = { inspect ->
            for ((index, line) in draft.cart.withIndex()) key(line.key, line.pool, index) {
                val item = byKey[line.key]
                fun replace(next: RedLine) = buy(draft.copy(cart = draft.cart.toMutableList().apply {
                    if (next.count == 0) removeAt(index) else set(index, next)
                }))
                ShareTile(Modifier.fillMaxWidth()) {
                    val cost = item?.let { line.redCost(it) }
                    ProductLabel(item, item?.name ?: line.key, cost?.let { euros(it) }.orEmpty(), Modifier.fillMaxWidth(), inspect)
                    Counter("Количество", line.count, 0..999) { replace(line.copy(count = it)) }
                    if (item?.redKind == "cyberware") ChooseRow("Расположение", locations, listOf(line.location)) {
                        replace(line.copy(location = it))
                    }
                    if (draft.method == "complete" && item?.fashion == true)
                        ChooseRow("Оплата", listOf("general" to "Основной бюджет", "fashion" to "Одежда"),
                            listOf(line.pool)) { replace(line.copy(pool = it)) }
                    ShareTextButton({ replace(line.copy(count = 0)) }) { Text("Убрать из корзины") }
                }
            }
        })
}
