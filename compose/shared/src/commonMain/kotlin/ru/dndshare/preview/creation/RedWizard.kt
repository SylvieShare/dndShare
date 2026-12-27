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
    val start = rememberRequest(context.sourceVersionId) {
        redCore() to space.characters.openRedWizard(context.sourceVersionId)
    }
    val catalogue = rememberRequest(space, cache = { space.catalogue.cachedRed() }) { space.catalogue.red() }
    val artwork = rememberRequest(context.sourceVersionId) {
        space.catalogue.offline(context.sourceId)?.metadata?.takeIf { it.types.isNotEmpty() }
            ?: space.catalogue.metadata(context)
    }
    Loaded(start) { (core, checkpoint) ->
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
        fun invalid(index: Int): String? {
            if (index == 5) {
                if (versions.isEmpty()) return "Дождитесь загрузки каталога RED."
                return runCatching { core.assemble(draft.copy(name = "Проверка"), versions, false) }
                    .exceptionOrNull()?.message
            }
            return core.validate(draft, index)
        }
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
            if (space.user == null && !preview) {
                action.run { checkpoint.save(draft);nav.loginForWizard(space.characters.prepareLogin(context.sourceVersionId, draft)) }
                return
            }
            action.run {
                checkpoint.save(draft)
                val document = try { core.assemble(draft, versions, partial) }
                    catch (e: IllegalArgumentException) { throw Problem(400, e.message ?: "Проверьте параметры RED.") }
                if (preview) {
                    val sheet = CharacterSheet("CYBERPUNK_RED", 0, document, 0,
                        sourceId = context.sourceId, sourceName = context.sourceName, sourceVersionId = context.sourceVersionId,
                        sourceVersion = context.version)
                    nav.preview = SheetPreview(SavedSheet(sheet), Library(HandbookMetadata(), versions.associateBy { it.id }))
                    nav.go("/chars/preview")
                } else {
                    val uuid = space.characters.create(template.id, context.sourceVersionId, document)
                    try { checkpoint.complete() } catch (e: Exception) { e.explanation() }
                    nav.go("/char/$uuid")
                }
            }
        }
        val incomplete = remember(draft, versions) { steps.indices.any { invalid(it) != null } }
        CreationBar(action.busy, if (incomplete) ({ confirmation = "partial" }) else null, { confirmation = "reset" })
        if (confirmation.isNotEmpty()) {
            val partial = confirmation == "partial"
            WizardConfirmation(
                if (partial) "Создать неполный лист?" else "Сбросить создание?",
                if (partial) "Лист будет отмечен как неполный. Несовместимые покупки и импланты могут быть исключены."
                else "Параметры, история и содержимое корзины будут очищены.",
                if (partial) "Создать" else "Сбросить",{ confirmation="" },destructive=!partial,
            ) { if (partial) finish(true) else update(RedDraft()) }
        }
        Column(Modifier.fillMaxSize()) {
            var showCart by remember(step) { mutableStateOf(false) }
            WizardFrame(stages, step, step + 1, action.busy, ::move, footer = {
                ShareSecondaryButton({ if (step == 0) nav.back() else move(step - 1) }, enabled = !action.busy) {
                    Text(if (step > 0) "Назад" else "Отмена")
                }
                if (step == 5) CartButton(draft.cart.sumOf { it.count }) { showCart = true }
                else Spacer(Modifier.weight(1f))
                if (step == 6) ShareTextButton({ finish(true, preview = true) }, enabled = !action.busy) { Text("Предпросмотр") }
                ShareButton({ if (step == 6) finish(false) else move(step + 1) }, busy = action.busy) {
                    Text(if (step == 6) if (space.user == null) "Войти" else "Создать" else "Далее")
                }
            }) {
                Feedback(action)
                Kicker("Cyberpunk RED · Core 1.25")
                Display(steps[step], 28f)
                when (step) {
                    0 -> RedRole(core, draft, versions, ::update)
                    1 -> LifePath(core, draft, ::update)
                    2 -> {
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
                            if (it != draft.method) update(draft.method(it))
                        }
                    }
                    3 -> RedAttributes(core, draft, ::update)
                    4 -> RedSkills(core, draft, ::update)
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
