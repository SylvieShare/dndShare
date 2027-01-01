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
import androidx.compose.ui.text.font.FontWeight
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*
import ru.dndshare.data.searchKey
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*
import kotlin.random.Random

internal fun euros(value:Double)=value.toString().removeSuffix(".0")+" €$"

@Composable
internal fun RedRole(core: RedCore, draft: RedDraft, items: List<CatalogueItem>, recipes: StartingRecipes, collectionCover: String?, change: (RedDraft) -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(true) }
    var requested by remember { mutableStateOf<String?>(null) }
    val nav = LocalNav.current
    val cards = remember(core, items, collectionCover) {
        val art = items.filter { it.redKind == "role" }.associateBy { it.redKey }
        core.roles.map { role ->
            val key = role.text("key")
            val item = art["role-$key"]
            WizardCard(key, role.text("name"), item?.coverImageUrl?.takeIf { it.isNotBlank() } ?: collectionCover, "",
                icon = item?.iconImageUrl, reserveCover = true)
        }
    }
    val scroll = LocalWizardScroll.current
    var offset by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(choosing) { scroll.scrollTo(if (choosing) offset else 0) }
    if (choosing) {
        ShareTextButton({ nav.picker = true }) { Text("Другая система") }
        WizardGallery(cards, draft.role, panoramic = true, maxColumns = 2) {
            offset = scroll.value
            if (it!=draft.role) requested=it else choosing=false
        }
        requested?.let { target ->
            WizardConfirmation("Изменить роль?",
                "Навыки, броски и комплект будут сброшены. Ответы роли сохранятся в черновике. Покупки останутся в корзине.",
                "Изменить",{ requested=null }) {
                change(draft.role(target))
                choosing=false
            }
        }
        return
    }
    ShareTextButton({ choosing = true }) { Text("‹  К выбору роли") }
    val card = cards.first { it.key == draft.role }
    WizardCover(card, true, Modifier.widthIn(max = 620.dp).fillMaxWidth(), 2.8f)
    ShareSection("О роли") {
        Text(core.template(draft).text("overview").ifBlank { core.template(draft).text("description") }, color = Share.colors.secondary)
    }
    val allocation=core.allocation(draft)
    if (allocation.costs.isNotEmpty()) ShareSection("Специальности роли") {
        val invalid = core.validate(draft, 0) != null
        if (invalid && recipes.issue == null) ShareTextButton({ change(draft.copy(roleChoices = null)) }) {
            Text("Вернуть начальное распределение")
        }
        RedRolePoints(allocation,editable=true,enabled=!invalid) { key,points ->
            change(core.updateRolePoints(draft,key,points))
        }
    }
    if ("pharmaceuticals" in allocation.costs) {
        ShareSection("Рецепты · " + recipes.selected.size + " / " + recipes.limit) {
            if (recipes.issue != null) {
                ShareHint(recipes.issue.orEmpty())
                if (items.isNotEmpty()) ShareSecondaryButton({
                    change(draft.copy(roleChoices = recipes.repairedChoices))
                }) { Text("Оставить доступные рецепты") }
            } else if (recipes.limit == 0) ShareHint("Вложите очки в фармацевтику, чтобы выбрать рецепты.")
            if (recipes.available.isEmpty()) ShareHint("В справочнике пока нет доступных рецептов.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (recipe in recipes.available) {
                    ShareChip(selected = recipe.redKey in recipes.selected, enabled = recipes.enabled(recipe),
                        onClick = { change(core.toggleStartingRecipe(draft, recipe)) }) { Text(recipe.name) }
                }
            }
        }
    }
}

@Composable
internal fun LifePath(core: RedCore, draft: RedDraft, change: (RedDraft) -> Unit) {
    ShareSection("Родной язык и район") {
        ShareLabeledField(draft.language, { change(draft.copy(language = it)) }, "Родной язык", hint = "ранг ${draft.nativeRank}")
        ShareHint("Первые четыре ранга родного языка не расходуют очки навыков.")
        ShareLabeledField(draft.home, { change(draft.copy(home = it)) }, "Родной район")
    }
    for ((role, list) in listOf(false to core.data["lifepath"], true to core.template(draft)["life"])) {
        val fields = list.arrayValue().filterIsInstance<JsonArray>()
        if (fields.isEmpty()) continue
        ShareSection(if (role) "Путь роли · " + core.template(draft).text("name") else "Происхождение") {
            ShareAdaptiveGrid(fields,324.dp,2,{ it[0].jsonPrimitive.content }) { pair ->
                val field=pair[0].jsonPrimitive.content
                val label=pair[1].jsonPrimitive.content
                val old=if (role) draft.roleLife else draft.life
                ShareLabeledField(old[field].orEmpty(),{
                    val updated=old+(field to it)
                    change(if (role) draft.copy(roleLife=updated) else draft.copy(life=updated))
                },label)
            }
        }
    }
}

@Composable
internal fun RedAttributes(core: RedCore, draft: RedDraft, metadata:HandbookMetadata?, change: (RedDraft) -> Unit) {
    val scores = core.attributes(draft)
    val spent = scores.values.sum()
    val manual = draft.method == "complete"
    val mode = redMethods.firstOrNull { it.first == draft.method }?.second.orEmpty()
    if (manual) {
        ShareSection(mode) {
            ShareValueRow("Осталось очков", (core.statBudget - spent).toString(),
                valueColor = if (spent > core.statBudget) Share.colors.danger else Share.colors.highlight)
            ShareHint("Допустимые значения от ${core.minStat} до ${core.maxStat}. Уменьшите одну характеристику, чтобы освободить очки для другой.")
        }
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
        var confirm by remember { mutableStateOf(false) }
        fun roll() {
            change(draft.copy(stats=emptyMap(),rolls=List(if (draft.method=="streetrat") 1 else core.stats.size) { Random.nextInt(1,11) }))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ShareButton({ if (draft.rolls.isEmpty()) roll() else confirm=true }) {
                Text(if (draft.rolls.isEmpty()) "Бросить кубики" else "Перебросить")
            }
            Text(if (draft.method == "streetrat") "1к10" else "${core.stats.size}к10",
                color = Share.colors.highlight, fontWeight = FontWeight.Bold)
        }
        ShareHint(if (draft.method == "streetrat") "$mode · Один бросок выбирает строку таблицы роли для всех характеристик."
            else "$mode · Для каждой характеристики свой бросок. Он выбирает строку в её столбце таблицы роли.")
        if (confirm) WizardConfirmation("Перебросить характеристики?","Текущие результаты будут заменены.",
            "Перебросить",{ confirm=false }) { roll() }
        if (draft.rolls.isNotEmpty()) FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),
            verticalArrangement=Arrangement.spacedBy(6.dp)) {
            for (value in draft.rolls) SystemDie(10,30.dp,face=value)
        }
    }
    val words=remember(metadata) {
        val dict=metadata?.suggestTypes?.firstOrNull { it.name=="Характеристики" }
        redWords(dict?.id,metadata?.suggests.orEmpty()).mapKeys { it.key.uppercase() }
    }
    ShareAdaptiveGrid(core.stats,154.dp,5,{it.text("key")}) { row ->
        val key=row.text("key")
        val n=scores.getValue(key)
        val word=words[key]
        val name=word?.value?.takeIf { it.isNotBlank() } ?: row.text("name")
        ShareTile(Modifier.fillMaxWidth(),padding=PaddingValues(12.dp),gap=6.dp) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                if (word?.iconImageUrl!=null) Artwork(word.iconImageUrl,name,Modifier.size(32.dp),handbook=true,fit=true)
                Kicker(key)
                Spacer(Modifier.weight(1f))
                if (draft.method!="complete") Text(if (draft.rolls.isEmpty()) "—" else n.toString(),
                    fontSize=23.sp,color=Share.colors.highlight)
            }
            Text(name, fontWeight = FontWeight.SemiBold)
            if (manual) {
                val limit = (core.statBudget - spent + n).coerceIn(core.minStat, core.maxStat)
                CompactCounter(name, n, core.minStat..limit) { change(draft.copy(stats = draft.stats + (key to it))) }
            }
            word?.desc?.takeIf { it.isNotBlank() }?.let { ShareHint(plain(it)) }
        }
    }
}

@Composable
internal fun RedSkills(core: RedCore, draft: RedDraft, metadata:HandbookMetadata?, change: (RedDraft) -> Unit) {
    val words=remember(metadata) {
        redWords(metadata?.suggestTypes?.firstOrNull { it.name=="Навыки" }?.id,metadata?.suggests.orEmpty())
    }
    val scores=remember(core,draft.stats,draft.role,draft.method,draft.rolls) { core.attributes(draft) }
    val ranks = core.ranks(draft)
    val minimums = core.minimums(draft)
    val spent = core.skillCost(draft,ranks)
    var query by rememberSaveable { mutableStateOf("") }
    val groups=core.data["groups"].objectValue()
    var filter by rememberSaveable { mutableStateOf("") }
    val visible=core.skills.filter { it.text("key") in ranks }
    val groupRows=groups.filterKeys { id -> visible.any { it.text("groupKey")==id } }
        .map { it.key to it.value.jsonPrimitive.content }
    ShareSection("Очки навыков") {
        ShareValueRow("Распределено","$spent / "+core.skillBudget)
        ShareSegmentMeter(Share.colors.highlight,spent,core.skillBudget)
        if (draft.method=="streetrat") ShareHint("Родной язык · "+draft.language+" · ранг $nativeLanguageGrant бесплатно")
        else ShareHint(if(spent<=core.skillBudget) "Осталось очков · "+(core.skillBudget-spent)
            else "Сверх бюджета · "+(spent-core.skillBudget))
    }
    RedSpecializations(core,draft,scores,spent,change)
    val special=visible.filter { it.text("specializationKind") in setOf("science","instrument") }
    if (special.isNotEmpty()) ShareSection("Начальные специализации") {
        ShareAdaptiveGrid(special,260.dp,2,{it.text("key")}) { row ->
            val key=row.text("key")
            ShareLabeledField(draft.specializations[key].orEmpty(),{
                change(draft.copy(specializations=draft.specializations+(key to it)))
            },row.text("name"))
        }
    }
    ShareHint("База навыка складывается из характеристики и ранга. При проверке добавляется к10.")
    ChooseRow("Группа",listOf("" to "Все группы")+groupRows,listOf(filter)) { filter=it }
    SearchField(query,"Название навыка") { query=it }
    val term = query.searchKey()
    val shown = visible.filter { row ->
        val skill = row.text("key")
        (filter.isBlank() || row.text("groupKey") == filter) && (term.isEmpty() ||
            term in row.text("name").searchKey() || term in row.text("statKey").searchKey() ||
            term in core.specialization(draft,skill).orEmpty().searchKey() ||
            term in words[skill]?.value.orEmpty().searchKey())
    }.groupBy { it.text("groupKey") }
    if (shown.isEmpty()) ShareHint("Навыки не найдены.")
    for ((id,label) in groupRows) {
        val rows=shown[id] ?: continue
        key(id) {
            ShareSection(label) {
                ShareAdaptiveGrid(rows,285.dp,2,{it.text("key")}) { row ->
                    val skill=row.text("key")
                    val rank=ranks.getValue(skill)
                    val cost=core.skillPrice(skill)
                    val name=words[skill]?.value?.takeIf { it.isNotBlank() } ?: row.text("name")
                    val stat=row.text("statKey")
                    val score=scores[stat] ?: 0
                    val word=words[skill]
                    val hint=word?.desc?.takeIf { it.isNotBlank() }?.let(::plain) ?: row.text("description")
                    var open by rememberSaveable(skill) { mutableStateOf(false) }
                    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            if (word?.iconImageUrl!=null) Artwork(word.iconImageUrl,name,Modifier.size(28.dp),handbook=true,fit=true)
                            Text(name,Modifier.weight(1f),fontWeight=FontWeight.SemiBold)
                            if (cost > 1) Text("×$cost", color=Share.colors.warning, fontWeight=FontWeight.Bold)
                            if (hint.isNotBlank()) ShareIconButton({ open=!open },Modifier.size(36.dp)) {
                                Icon(painterResource(Res.drawable.lucide_info),"Описание · $name",
                                    Modifier.size(17.dp),if (open) Share.colors.highlight else Share.colors.muted)
                            }
                        }
                        if (open) {
                            if (cost > 1) ShareHint("Каждый ранг стоит $cost очк. навыков.")
                            ShareHint(hint)
                        }
                        RedStartingRank(core,skill,score,rank,minimums[skill] ?: 0,spent,draft.method=="streetrat") {
                            change(draft.copy(skills=draft.skills+(skill to it)))
                        }
                        if (rank>0 && row.text("specializationKind").isNotBlank() && row !in special) {
                            if (skill in setOf("language","local-expert")) ShareHint(core.specialization(draft,skill).orEmpty())
                            else ShareLabeledField(draft.specializations[skill].orEmpty(),{
                                change(draft.copy(specializations=draft.specializations+(skill to it)))
                            },"Специализация")
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RedShop(draft: RedDraft, role: JsonObject, items: List<CatalogueItem>, metadata: HandbookMetadata,
    review: RedLoadoutReview, startingHumanity: Int, showCart: Boolean, openCart: () -> Unit,
    closeCart: () -> Unit, change: (RedDraft) -> Unit) {
    val byKey = remember(items) { items.filterNot { it.hidden }.associateBy { it.redKey } }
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
    val balance = remember(draft.cart, draft.method, byKey) { redBudgetReview(draft, byKey) }
    val start = redStartingBudget(draft.method)
    val goods = remember(items) { items.filter { it.redShopProduct() } }
    val locations = listOf("" to "Автоматически", "body" to "Тело", "left-eye" to "Левый глаз",
        "right-eye" to "Правый глаз", "flesh-arm-left" to "Левая рука", "flesh-arm-right" to "Правая рука",
        "flesh-leg-left" to "Левая нога", "flesh-leg-right" to "Правая нога")
    ShopWorkspace(showCart, closeCart, ru.dndshare.data.Library(metadata, items.associateBy { it.id }), goods, draft.cart.sumOf { it.count },
        included=if (draft.method=="complete") null else ({
            ShareSection("Комплект роли") {
                val kit = remember(draft.kit,role) { runCatching { redKit(draft,role) }.getOrNull() }
                var expanded by rememberSaveable { mutableStateOf(false) }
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
                if (kit == null) ShareHint("Выберите вариант комплекта заново.")
                else ShareValueRow("Позиций · "+kit.size,if (expanded) "Свернуть" else "Показать",
                    filled=true,onClick={expanded=!expanded})
                if (expanded) for (line in kit.orEmpty()) ShareValueRow(byKey[line.key]?.name ?: line.key,line.count.toString())
            }
        }),
        price = { it.facts.text("price") + " €$" }, quantity = { it.facts["quantity"].number(1) },
        canBuy = { balance.offer(it) != null },
        buy = { product -> balance.offer(product)?.let { buy(draft.copy(cart = draft.cart + it)) } },
        budget = {
            RedBudgetTotals(start, balance.remaining, compact = false)
            RedLoadoutFeedback(review, startingHumanity, balance.issues, budgetError)
        },
        cartTotals = { RedBudgetTotals(start, balance.remaining, compact = true) },
        compactCart = {
            CartPreview(draft.cart, draft.cart.sumOf { it.count }, openCart) { line ->
                val item = byKey[line.key]
                CartPreviewRow(item?.name ?: line.key, line.count, item?.let { line.redCost(it) }?.let(::euros))
            }
        },
        cartDialogFeedback = { RedLoadoutFeedback(review, startingHumanity, balance.issues, budgetError) },
        cart = { inspect ->
            for ((index, line) in draft.cart.withIndex()) key(line.key, line.pool, index) {
                val item = byKey[line.key]
                fun replace(next:RedLine) {
                    val updated=draft.copy(cart=draft.cart.toMutableList().apply {
                        if (next.count == 0) removeAt(index) else set(index, next)
                    })
                    // After a method change several lines may need correction before the budget fits.
                    if (next.count<line.count || (balance.issues.isNotEmpty() && next.pool!=line.pool)) {
                        change(updated)
                        budgetError=""
                    } else buy(updated)
                }
                ShareTile(Modifier.fillMaxWidth()) {
                    val cost = item?.let { line.redCost(it) }
                    ProductLabel(item, item?.name ?: line.key, cost?.let { euros(it) }.orEmpty(), Modifier.fillMaxWidth(), inspect)
                    WizardNumber("Количество",line.count,0..maxRedPurchaseCount) { replace(line.copy(count = it)) }
                    if (item?.redKind == "cyberware") ChooseRow("Расположение", locations, listOf(line.location)) {
                        replace(line.copy(location = it))
                    }
                    if (draft.method == "complete" && item?.fashion == true)
                        ChooseRow("Оплата", listOf("general" to "Основной бюджет", "fashion" to "Одежда"),
                            listOf(line.pool)) { replace(line.copy(pool = it)) }
                    else if (line.pool=="fashion") ShareTextButton({replace(line.copy(pool="general"))}) { Text("Оплатить из основного бюджета") }
                    ShareTextButton({ replace(line.copy(count = 0)) }) { Text("Убрать из корзины") }
                }
            }
        })
}
