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
            if (versions.isEmpty()) "Дождитесь загрузки каталога RED."
            else if (core.validate(draft,3)!=null) null
            else core.loadoutIssue(draft,versions)
        }
        val recipes = remember(core, draft.role, draft.roleChoices, versions) { core.recipeSelection(draft, versions) }
        val issues=remember(core,draft,loadout,recipes) { steps.indices.map { index ->
            when (index) {
                0 -> recipes.issue ?: core.validate(draft, 0)
                5 -> loadout
                else -> core.validate(draft, index)
            }
        } }
        fun invalid(index:Int)=issues[index]
        fun move(to: Int) {
            if (to !in steps.indices || action.busy) return
            if (to > step) for (index in step until to) {
                val failure = invalid(index)
                if (failure != null) { action.error = failure; return }
            }
            update(draft.copy(step = to))
        }
        fun finish(partial: Boolean, preview: Boolean = false) {
            if (!partial) for (index in steps.indices) {
                val issue = invalid(index)
                if (issue != null) {
                    update(draft.copy(step = index))
                    action.error = issue
                    return
                }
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
        val incomplete = issues.any { it!=null }
        val stale by checkpoint.changedElsewhere.collectAsState()
        if (stale) CreationBar(action.busy)
        else CreationBar(action.busy, if (incomplete) ({ confirmation = "partial" }) else null, { confirmation = "reset" })
        if (!stale) PendingCreation(checkpoint,action)
        if (confirmation.isNotEmpty()) {
            val partial = confirmation == "partial"
            WizardConfirmation(
                if (partial) "Создать неполный лист?" else "Сбросить создание?",
                if (partial) "Лист будет отмечен как неполный. Недоступные рецепты, несовместимые покупки и импланты могут быть исключены."
                else "Параметры, история и содержимое корзины будут очищены.",
                if (partial) "Создать" else "Сбросить",{ confirmation="" },destructive=!partial,
            ) { if (partial) finish(true) else update(RedDraft()) }
        }
        Column(Modifier.fillMaxSize()) {
            var showCart by remember(step) { mutableStateOf(false) }
            WizardFrame(stages,step,action.busy,issues[step],::move,
                back={ if (step==0) nav.back() else move(step-1) },
                finish={ finish(false) },signedIn=space.user!=null,preview={ finish(true,preview=true) },
                cartCount=if (step==5) draft.cart.sumOf { it.count } else null,
                showCart={ showCart=true },recover=if (stale) start::retry else null) {
                if (!stale) Feedback(action)
                if (!stale) PriorWizardCard(checkpoint,PriorWizardKind.Red,draft,action,core::priorDraft,facts=core::wizardFacts,
                    summary={ other ->
                        listOf(other.name.ifBlank { "Без имени" },core.template(other).text("name"),
                            steps[other.step]).joinToString(" · ")
                    }) { draft=it;showCart=false }
                Kicker("Cyberpunk RED · Core 1.25")
                Display(steps[step], 28f)
                when (step) {
                    0 -> {
                        RedRole(core, draft, versions, recipes, ::update)
                        if (recipes.issue != null && catalogue.failure != null) Loaded(catalogue) {}
                    }
                    1 -> LifePath(core, draft, ::update)
                    2 -> {
                        var requested by remember { mutableStateOf<String?>(null) }
                        val dictionary = artwork.value?.suggestTypes?.find { it.name == "Методы создания" }
                        val rows = artwork.value?.suggests?.get(dictionary?.id.toString()).orEmpty()
                        val methods = redMethods.map { (key, title) ->
                            val cover = rows.find { it.code == key && it.userId == null }?.coverImageUrl ?: dictionary?.coverImageUrl
                            WizardCard(key, title, cover, when (key) {
                                "streetrat" -> "Один бросок для всех характеристик, навыки и комплект роли."
                                "edgerunner" -> "Отдельные броски характеристик и навыки из списка роли."
                                else -> "Распределение очков и самостоятельные покупки."
                            })
                        }
                        WizardGallery(methods, draft.method, panoramic = true) {
                            if (it!=draft.method) requested=it
                        }
                        requested?.let { method ->
                            WizardConfirmation("Изменить способ создания?",
                                "Характеристики, навыки и снаряжение будут сброшены. Роль и жизненный путь сохранятся.",
                                "Изменить",{ requested=null }) { update(draft.method(method)) }
                        }
                    }
                    3 -> RedAttributes(core,draft,artwork.value,::update)
                    4 -> RedSkills(core,draft,artwork.value,::update)
                    5 -> Loaded(catalogue) { RedShop(draft, role, it, artwork.value ?: HandbookMetadata(), showCart, { showCart = false }, ::update) }
                    6 -> {
                        ShareLabeledField(draft.name, { update(draft.copy(name = it)) }, "Псевдоним")
                        PortraitField(draft.portrait, false, !action.busy) { update(draft.copy(portrait = it)) }
                        ShareValueRow("Роль", role.text("name") + " · 4")
                        ShareValueRow("Родной язык", draft.language)
                        ShareValueRow("Метод", stages[2].detail)
                        ShareValueRow("Очки навыков", core.skillCost(core.ranks(draft)).toString())
                        val balance = remember(draft, versions) {
                            runCatching { redBudget(draft, versions.associateBy { it.redKey }) }.getOrNull()
                        }
                        if (balance != null) {
                            ShareValueRow("Останется в кошельке", balance.general.toString().removeSuffix(".0") + " €$")
                            if (draft.method == "complete") ShareHint("Остаток бюджета одежды в кошелёк не переносится.")
                        }
                        ShareHint("Проверьте лист перед созданием. Для незавершённых выборов доступно создание неполного персонажа.")
                    }
                }
            }
        }
    }
}
