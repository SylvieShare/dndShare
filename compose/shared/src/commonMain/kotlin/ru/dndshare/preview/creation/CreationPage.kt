package ru.dndshare.preview.creation

import ru.dndshare.preview.*

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.resources.Res
import ru.sylvieshare.ui.*

private data class Setup(val template: CharacterTemplate, val content: CreationContext)

@Composable
internal fun CreationPage(startEdition: GameContext, sources: List<GameSource>, account: Account) {
    val nav = LocalNav.current
    val owner = LocalSpace.current.user?.id
    val guest = nav.guestWizard
    var picked by rememberSaveable(startEdition.sourceVersionId) {
        mutableLongStateOf(guest?.edition ?: startEdition.sourceVersionId)
    }
    if (owner != null && guest != null) {
        ResumeWizard(account, owner, guest) {
            picked = guest.edition
            nav.guestWizard = null
        }
        return
    }
    val versions = sources.firstOrNull { source -> source.versions.any { it.id == picked } }?.let { source ->
        source.versions.map { source.context(it) }
    }.orEmpty().ifEmpty { listOf(startEdition) }
    val edition = versions.firstOrNull { it.sourceVersionId == picked } ?: startEdition
    CompositionLocalProvider(LocalEdition provides edition) {
        key(edition.sourceVersionId) { CreationWorkspace(edition, versions) { picked = it.sourceVersionId } }
    }
}

@Composable
private fun CreationWorkspace(edition: GameContext, versions: List<GameContext>, select: (GameContext) -> Unit) {
    val space = LocalSpace.current
    val nav = LocalNav.current
    val kind = when {
        edition.sourceName.contains("Vampire", true) || edition.version.contains("V20", true) -> "VTM20"
        edition.sourceName.contains("Cyberpunk", true) -> "CYBERPUNK_RED"
        else -> "DND5"
    }
    val start = rememberRequest(space, edition) {
        val template = space.characters.templates().firstOrNull { it.name == kind }
            ?: throw Problem(404, "Для этой системы пока нет шаблона.")
        val saved = nav.creating?.takeIf { nav.draftOwner == space.user?.id && it.editionId == edition.sourceVersionId }
            ?: space.characters.draft(edition.sourceVersionId)
        val draft = saved ?: CreationDraft(template = kind, version = edition.version, editionId = edition.sourceVersionId)
        val rules = WireJson.parseToJsonElement(Res.readBytes("files/creation.json").decodeToString()).jsonObject
        Setup(template, CreationContext(draft, emptyList(), HandbookMetadata(), rules))
    }
    Column(Modifier.fillMaxSize()) {
        if (start.value == null) CreationBar(false)
        Loaded(start) { setup ->
            if (kind == "CYBERPUNK_RED") {
                RedCreator(setup.template, edition)
            } else Wizard(setup, edition, space, versions, select)
        }
    }
}

@Composable
private fun ColumnScope.Wizard(
    setup: Setup, edition: GameContext, space: Workspace, versions: List<GameContext>, select: (GameContext) -> Unit,
) {
    val nav = LocalNav.current
    val action = rememberAction()
    var draft by remember(setup) { mutableStateOf(setup.content.draft) }
    val small = draft.template == "VTM20"
    val resources = rememberRequest(setup) {
        if (small) setup.content else {
            val library = space.catalogue.creationLibrary(edition)
            setup.content.copy(allItems = library.entries.values.toList(), metadata = library.metadata)
        }
    }
    val ctx = remember(resources.value, draft) { (resources.value ?: setup.content).copy(draft = draft) }
    val stages = wizardStages(ctx)
    val position = stages.indexOfFirst { it.id == draft.step }.coerceAtLeast(0)
    val step = stages[position].id
    val change: (CreationDraft) -> Unit = {
        draft = it
        nav.creating = it
        action.error = null
    }
    var reset by remember { mutableStateOf(false) }
    var incomplete by remember { mutableStateOf(false) }
    var notice by remember(setup) { mutableStateOf("") }
    val ready = resources.value != null
    LaunchedEffect(resources.value, draft.contentSources) {
        if (!ready) return@LaunchedEffect
        val refresh = ctx.refreshSelections()
        if (refresh.removed.isNotEmpty()) {
            notice = "Больше недоступны в выбранных источниках: " + refresh.removed.joinToString()
            change(refresh.draft)
        }
    }
    val unfinished = remember(ctx, ready) {
        !small && ready && (draft.name.isBlank() || (1..4).any { creationErrors(ctx, it).isNotEmpty() } ||
            equipmentErrors(ctx).isNotEmpty())
    }
    LaunchedEffect(draft, action.busy) {
        if (action.busy) return@LaunchedEffect
        delay(250)
        try { space.characters.saveDraft(draft) } catch (e: Exception) { action.error = e.explanation() }
    }
    fun errors(id: Int) = when (id) {
        6 -> listOfNotNull(ctx.shopBalance().problem)
        2 -> creationErrors(ctx, id) + equipmentErrors(ctx)
        else -> creationErrors(ctx, id)
    }
    fun move(target: Int) {
        if (target !in stages.indices || action.busy) return
        if (target > position) {
            for (p in position until target) {
                val failures = errors(stages[p].id)
                if (failures.isNotEmpty()) {
                    change(draft.copy(step = stages[p].id))
                    action.error = failures.first()
                    return
                }
            }
        }
        change(draft.copy(step = stages[target].id))
    }
    fun finish(partial: Boolean, preview: Boolean = false) {
        if (!ready || action.busy) return
        if (draft.buyEquipment) ctx.shopBalance().problem?.let { problem ->
            change(draft.copy(step = 6))
            action.error = problem
            return
        }
        if (!partial) for (stage in stages) {
            val failures = errors(stage.id)
            if (failures.isNotEmpty()) {
                change(draft.copy(step = stage.id))
                action.error = failures.first()
                return
            }
        }
        action.run {
            nav.creating = draft
            if (space.user == null && !preview) {
                nav.loginForWizard(space.characters.prepareLogin(draft))
                return@run
            }
            space.characters.saveDraft(draft)
            val named = if (partial && draft.name.isBlank()) ctx.copy(draft = draft.copy(name = "Без имени")) else ctx
            val doc = withContext(Dispatchers.Default) { assembleCharacter(named) }
            if (preview) {
                val sheet = CharacterSheet(draft.template, 0, doc, 0, sourceId = edition.sourceId,
                    sourceName = edition.sourceName, sourceVersionId = edition.sourceVersionId,
                    sourceVersion = edition.version, iconImageUrl = draft.iconUploadId?.let { "/api/storage/images/$it" })
                nav.preview = SheetPreview(SavedSheet(sheet), Library(ctx.metadata, ctx.items))
                nav.go("/chars/preview")
            } else {
                val id = space.characters.create(setup.template.id, edition.sourceVersionId, doc, draft.iconUploadId)
                nav.creating = null
                try { space.characters.clearDraft(edition.sourceVersionId) } catch (e: Exception) { e.explanation() }
                nav.go("/char/$id")
            }
        }
    }
    CreationBar(action.busy, partial = if (unfinished) ({ incomplete = true }) else null, reset = { reset = true })
    if (reset || incomplete) {
        val clearing = reset
        fun close() { reset = false; incomplete = false }
        ShareDialog(
            onDismissRequest = ::close,
            title = { ShareHeading(if (clearing) "Сбросить создание?" else "Создать неполноценного персонажа?") },
            text = { Text(if (clearing) "Выборы и введённые данные этой редакции будут удалены."
                else "Не все обязательные поля заполнены. Недостающие данные придётся внести в лист вручную.") },
            confirmButton = { ShareButton({
                close()
                if (clearing) {
                    notice = ""
                    val clean = CreationDraft(template = draft.template, version = draft.version, editionId = draft.editionId)
                    action.run { space.characters.clearDraft(draft.editionId); change(clean) }
                } else finish(true)
            }, destructive = clearing) { Text(if (clearing) "Сбросить" else "Создать") } },
            dismissButton = { ShareTextButton(::close) { Text("Отмена") } },
        )
    }
    val issue = remember(ctx, step, ready) { if (ready) errors(step).firstOrNull() else null }
    var showCart by remember(step) { mutableStateOf(false) }
    val canAdvance = ready && issue == null
    WizardFrame(stages, position, if (canAdvance) position + 1 else position, action.busy, ::move,
        footer = {
            ShareSecondaryButton({ if (position == 0) nav.back() else move(position - 1) },
                enabled = !action.busy) { Text(if (position == 0) "Отмена" else "Назад") }
            if (step == 6) CartButton(draft.cart.sumOf { it["count"].number() }) { showCart = true }
            else if (issue != null && step != 5) Text(issue, Modifier.weight(1f), color = Share.colors.secondary,
                style = MaterialTheme.typography.labelSmall, maxLines = 3)
            else Spacer(Modifier.weight(1f))
            if (step == 5 && !small) {
                ShareTextButton({ finish(true, preview = true) }, enabled = ready && !action.busy) { Text("Предпросмотр") }
            }
            ShareButton({
                if (step == 5) finish(false) else move(position + 1)
            }, enabled = canAdvance, busy = action.busy) {
                Text(if (step != 5) "Далее" else if (space.user == null) "Войти" else "Создать")
            }
        }) {
        Feedback(action)
        Loaded(resources) {
            if (notice.isNotBlank()) ShareTile(Modifier.fillMaxWidth()) {
                ShareHint(notice)
                ShareTextButton({ notice = "" }) { Text("Понятно") }
            }
            when (step) {
                0 -> VersionAndBooks(ctx, versions, { target ->
                    action.run {
                        space.characters.saveDraft(draft)
                        select(target)
                    }
                }, change)
                1 -> IllustratedStage(ctx, "race", 8L, if (draft.version == "2024") "Вид" else "Раса",
                    if (draft.version == "2024") "О виде" else "О расе", change) {
                    FamilyBranch(ctx, "subrace", "Разновидность", change)
                    val variants = ctx.raceData.flatMap { it["variants"].arrayValue() }.map { it.jsonObject }
                    if (variants.isNotEmpty()) WizardPanel("Вариант") {
                        for (row in variants) ShareTile(Modifier.fillMaxWidth(), selected = draft.raceVariant == row.text("value"),
                            color = Share.colors.raised, onClick = { change(chooseCreationVariant(ctx, row.text("value"))) }) {
                            Text(row.text("label").ifBlank { row.label() })
                            val detail = row.text("description").ifBlank { row.text("desc") }.ifBlank { row.text("size_description") }
                            if (detail.isNotBlank()) RichDescription(detail)
                            for (benefit in row["benefits"].arrayValue()) {
                                val text = benefit.objectValue().text("text")
                                if (text.isNotBlank()) ShareHint(text)
                            }
                        }
                    }
                    FeatureSummary(ctx.features(true).filterNot { it.data["choice_only"] == JsonPrimitive(true) })
                    DraftChoices(ctx, step, change)
                }
                2 -> IllustratedStage(ctx, "charClass", 9L, "Класс", "О классе", change) {
                    if (ctx.item("charClass")?.data?.get("subclass_level").number(3) == 1)
                        FamilyBranch(ctx, "subclass", "Подкласс", change)
                    FeatureSummary(ctx.features(false))
                    val granted = remember(ctx) {
                        creationEvaluation(ctx).values["spells"].objectValue()["grants"].arrayValue()
                            .mapNotNull { ctx.items[it.objectValue()["id"].referenceId()] }.distinctBy { it.id }
                    }
                    GrantedSpells(ctx, granted)
                    val casting = ctx.classChoice("spellcasting")
                    if (casting["start_level"].number(1) <= 1) {
                        if (casting.text("note").isNotBlank()) RichDescription(casting.text("note"))
                        if (draft.version == "2024" && casting.text("selection_mode") == "spellbook")
                            ShareHint("Выберите заклинания для книги. После создания отметьте подготовленные заклинания в листе.")
                        else if (casting["prepares"] == JsonPrimitive(true) && casting["spells_known"].number() == 0)
                            ShareHint("Заклинания первого круга можно готовить каждый день из списка класса.")
                    }
                    DraftChoices(ctx, step, change)
                    ShopSwitch(ctx, change)
                    if (!draft.buyEquipment) Equipment(ctx, change)
                }
                3 -> IllustratedStage(ctx, "background", 11L, "Предыстория", "О предыстории", change) {
                    val bg = ctx.item("background")
                    val origin = ctx.items[bg?.data?.get("origin_feat_id").referenceId()]
                    if (origin != null) FeatureSummary(listOf(origin), "Черта происхождения")
                    if (bg != null && bg.data.text("feature_desc").isNotBlank())
                        WizardPanel(bg.data.text("feature").ifBlank { "Особенность" }) { RichDescription(bg.data.text("feature_desc")) }
                    if (bg != null && draft.version == "2024") {
                        val gold = bg.data["starting_gold"].number(50)
                        val selected = ctx.picked("backgroundGold").firstOrNull() == "yes"
                        ScrollTabs(listOf("Комплект", "$gold зм"), if (selected) 1 else 0) { choice ->
                            change(draft.copy(choices = draft.choices + ("backgroundGold" to listOf(if (choice == 1) "yes" else "no"))))
                        }
                    }
                    DraftChoices(ctx, step, change)
                    if (draft.buyEquipment && draft.version == "2014")
                        ShareHint("Снаряжение и деньги предыстории заменены закупкой за стартовое золото класса.")
                    if (!draft.buyEquipment || draft.version == "2024") {
                        val (items, money) = backgroundEquipment(ctx)
                        EquipmentSummary(ctx, items, money["3"] ?: 0)
                    }
                }
                4 -> Attributes(ctx, change)
                5 -> Persona(ctx, action.busy, change)
                6 -> Shop(ctx, showCart, { showCart = false }, change)
            }
        }
    }
}
