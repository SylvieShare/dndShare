package ru.dndshare.preview.creation

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal val redMethods = listOf("streetrat" to "Уличная крыса", "edgerunner" to "Эджраннер", "complete" to "Полный пакет")
private enum class RedFinish { Preview, Create, Partial }

private val steps = listOf("Роль", "Жизненный путь", "Способ создания", "Характеристики", "Навыки", "Магазин", "Завершение")

@Composable
internal fun RedCreator(template: CharacterTemplate, context: GameContext) {
    val space = LocalSpace.current
    val nav = LocalNav.current
    val invitation = LocalCreationInvitation.current
    val start = rememberRequest(context.sourceVersionId) {
        redCore() to space.characters.openRedWizard(context.sourceVersionId)
    }
    val catalogue = rememberRequest(space, cache = { space.catalogue.cachedRed() }) { space.catalogue.red() }
    val artwork = rememberRequest(context.sourceVersionId) {
        space.catalogue.offline(context.sourceId)?.metadata?.takeIf { it.types.isNotEmpty() }
            ?: space.catalogue.metadata(context)
    }
    WizardLoaded(start) { (core, checkpoint) ->
        val action = rememberAction()
        val write=rememberWizardWrite(checkpoint,action)
        var draft by remember(checkpoint) { mutableStateOf(checkpoint.initial) }
        var confirmation by remember { mutableStateOf("") }
        val step = draft.step.coerceIn(0,6)
        val role = core.template(draft)
        val versions = catalogue.value.orEmpty()
        val stages = steps.mapIndexed { i, label -> WizardStage(i, label, when (i) {
            0 -> role.text("name")
            2 -> redMethods.firstOrNull { it.first == draft.method }?.second.orEmpty()
            6 -> draft.name
            else -> ""
        }) }
        fun update(next: RedDraft) {
            draft = next
            action.error = null
            write(next)
        }
        val loadout=remember(core,versions,draft.role,draft.method,draft.kit,draft.cart,draft.rolls,draft.stats) {
            if (versions.isEmpty()) RedLoadoutReview(issue = "Дождитесь загрузки каталога RED.")
            else if (core.validate(draft,3)!=null) RedLoadoutReview()
            else core.reviewLoadout(draft,versions)
        }
        val recipes = remember(core, draft.role, draft.roleChoices, versions) { core.recipeSelection(draft, versions) }
        val issues=remember(core,draft,loadout,recipes) { steps.indices.map { index ->
            when (index) {
                0 -> recipes.issue ?: core.validate(draft, 0)
                5 -> loadout.issue
                else -> core.validate(draft, index)
            }
        } }
        val ready=versions.isNotEmpty()
        val firstIssue=issues.indexOfFirst { it!=null }.takeIf { it>=0 }
        val stale by checkpoint.changedElsewhere.collectAsState()
        val pending by checkpoint.pendingCreation.collectAsState()
        val busy=action.busy || pending!=null
        // A restored draft may point past a now-invalid choice. Wait for the
        // catalogue before moving it and never touch a submitted operation.
        LaunchedEffect(checkpoint,ready,firstIssue,step,busy,stale) {
            if (busy || stale) return@LaunchedEffect
            if (confirmation=="partial" && (!ready || firstIssue==null)) confirmation=""
            if (ready && firstIssue!=null && firstIssue<step) {
                update(draft.copy(step=firstIssue))
                action.error="Проверьте шаг «"+steps[firstIssue]+"»."
            }
        }
        fun move(to: Int) {
            if (to !in steps.indices || busy || stale) return
            if (firstIssue!=null && to>firstIssue) {
                action.error=issues[firstIssue]
                return
            }
            update(draft.copy(step = to))
        }
        fun finish(mode:RedFinish) {
            if (busy || stale || !ready) return
            val partial=mode==RedFinish.Partial
            val preview=mode==RedFinish.Preview
            if (partial && firstIssue==null) return
            if (!partial && firstIssue!=null) {
                update(draft.copy(step=firstIssue))
                action.error=issues[firstIssue]
                return
            }
            val submitted = draft
            if (space.user == null && !preview) {
                action.run { checkpoint.save(submitted);nav.loginForWizard(space.characters.prepareLogin(context.sourceVersionId, submitted)) }
                return
            }
            action.run {
                checkpoint.save(submitted)
                val document = try { core.assemble(submitted, versions, partial) }
                    catch (e: IllegalArgumentException) { throw Problem(400, e.message ?: "Проверьте параметры RED.") }
                if (preview) {
                    val sheet = CharacterSheet("CYBERPUNK_RED", 0, document, 0,
                        sourceId = context.sourceId, sourceName = context.sourceName, sourceVersionId = context.sourceVersionId,
                        sourceVersion = context.version)
                    nav.preview = SheetPreview(SavedSheet(sheet), Library(HandbookMetadata(), versions.associateBy { it.id }))
                    nav.go("/chars/preview")
                } else {
                    val uuid = checkpoint.create(space.characters,submitted,template.id,context.sourceVersionId,document,invitation=invitation)
                    nav.afterCreation(space,uuid,invitation)
                }
            }
        }
        if (stale) CreationBar(action.busy)
        else CreationBar(busy, if (firstIssue!=null) ({ confirmation = "partial" }) else null,
            { confirmation = "reset" },partialEnabled=ready)
        if (!stale) PendingCreation(checkpoint,action)
        if (confirmation.isNotEmpty()) {
            val partial = confirmation == "partial"
            WizardConfirmation(
                if (partial) "Создать неполный лист?" else "Сбросить создание?",
                if (partial) "Лист будет отмечен как неполный. Недоступные рецепты, несовместимые покупки и импланты могут быть исключены."
                else "Параметры, история и содержимое корзины будут очищены.",
                if (partial) "Создать" else "Сбросить",{ confirmation="" },destructive=!partial,
            ) { if (partial) finish(RedFinish.Partial) else update(RedDraft()) }
        }
        Column(Modifier.fillMaxSize()) {
            var showCart by remember(step) { mutableStateOf(false) }
            WizardFrame(stages,step,busy,if (firstIssue!=null && step>=firstIssue) issues[firstIssue] else null,::move,
                back={ if (step==0) nav.back() else move(step-1) },
                finish={ finish(RedFinish.Create) },signedIn=space.user!=null,preview={ finish(RedFinish.Preview) },
                reachable=firstIssue ?: steps.lastIndex,previewEnabled=ready && firstIssue==null,
                cartCount=if (step==5) draft.cart.sumOf { it.count } else null,
                showCart={ showCart=true },recover=if (stale) start::retry else null) {
                if (!stale) Feedback(action)
                if (!ready && (!catalogue.loading || step<5)) {
                    if (catalogue.loading) ShareHint("Загружаем каталог RED…")
                    else {
                        ShareHint(catalogue.failure ?: "В каталоге RED нет записей.")
                        ShareTextButton(catalogue::retry) { Text("Загрузить каталог снова") }
                    }
                }
                if (!stale) PriorWizardCard(checkpoint,PriorWizardKind.Red,draft,action,core::priorDraft,facts=core::wizardFacts,
                    summary={ other ->
                        listOf(other.name.ifBlank { "Без имени" },core.template(other).text("name"),
                            steps[other.step]).joinToString(" · ")
                    }) { draft=it;showCart=false }
                Kicker("Cyberpunk RED · Core 1.25")
                Display(steps[step], 28f)
                val cover = when (step) {
                    1 -> "Местности"
                    3 -> "Характеристики"
                    4 -> "Навыки"
                    else -> null
                }
                if (cover != null) artwork.value?.suggestTypes?.find { it.name == cover }
                    ?.coverImageUrl?.takeIf { it.isNotBlank() }?.let {
                        Artwork(it, steps[step], Modifier.fillMaxWidth().heightIn(min = 112.dp, max = 240.dp).aspectRatio(4.5f),
                            handbook = true)
                    }
                when (step) {
                    0 -> {
                        RedRole(core, draft, versions, recipes, artwork.value?.types?.find { it.name == "Роли" }?.coverImageUrl, ::update)
                    }
                    1 -> LifePath(core, draft, ::update)
                    2 -> {
                        var requested by remember { mutableStateOf<String?>(null) }
                        val dictionary = artwork.value?.suggestTypes?.find { it.name == "Методы создания" }
                        val rows = artwork.value?.suggests?.get(dictionary?.id.toString()).orEmpty()
                        val methods = redMethods.map { (key, title) ->
                            val cover = rows.find { it.code == key && it.userId == null }?.coverImageUrl ?: dictionary?.coverImageUrl
                            val budget = redStartingBudget(key)
                            val description = when (key) {
                                "streetrat" -> "Один бросок на все характеристики. Навыки и комплект определяет роль."
                                "edgerunner" -> "Бросок на каждую характеристику. Распределите ${core.skillBudget} очков между навыками роли."
                                else -> "Распределите очки характеристик (${core.statBudget}) и навыков (${core.skillBudget}). Снаряжение выбираете сами."
                            }
                            val funds = buildList {
                                add(euros(budget.general))
                                if (budget.fashion > 0) add("На одежду · " + euros(budget.fashion))
                            }
                            WizardCard(key, title, cover, description, facts = funds)
                        }
                        WizardGallery(methods, draft.method, panoramic = true) {
                            if (it!=draft.method) requested=it
                        }
                        requested?.let { method ->
                            WizardConfirmation("Изменить способ создания?",
                                "Характеристики и навыки будут сброшены. Роль, жизненный путь и корзина сохранятся. Проверьте покупки по новому бюджету.",
                                "Изменить",{ requested=null }) { update(draft.method(method)) }
                        }
                    }
                    3 -> RedAttributes(core,draft,artwork.value,::update)
                    4 -> RedSkills(core,draft,artwork.value,::update)
                    5 -> if (ready) RedShop(draft, role, versions, artwork.value ?: HandbookMetadata(),
                        loadout, core.attributes(draft).getValue("EMP") * 10, showCart,
                        { showCart = true }, { showCart = false }, ::update)
                    6 -> {
                        ShareLabeledField(draft.name, { update(draft.copy(name = it)) }, "Псевдоним")
                        PortraitField(draft.portrait, false, !action.busy) { update(draft.copy(portrait = it)) }
                        ShareValueRow("Роль", role.text("name") + " · 4")
                        ShareValueRow("Родной язык", draft.language)
                        ShareValueRow("Метод", stages[2].detail)
                        ShareValueRow("Очки навыков", core.skillCost(draft).toString())
                        if (ready && (firstIssue==null || firstIssue==steps.lastIndex)) {
                            val balance=remember(versions,draft.method,draft.cart) {
                                redBudget(draft,versions.filterNot { it.hidden }.associateBy { it.redKey })
                            }
                            ShareValueRow("Останется в кошельке",euros(balance.general),filled=true)
                            if (balance.fashion>0) ShareHint("Неиспользованный бюджет одежды · "+euros(balance.fashion)+". В кошелёк не переносится.")
                        }
                        if (firstIssue==null) ShareHint("В предпросмотре можно проверить готовый лист до создания персонажа.")
                    }
                }
            }
        }
    }
}
