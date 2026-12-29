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

internal val LocalCreationInvitation = compositionLocalOf<Invitation?> { null }

/** Creation is already committed. A failed membership change must never return the user to the submit button. */
internal suspend fun Navigation.afterCreation(space: Workspace,created: CreatedCharacter,invite: Invitation?) {
    if (invite != null && created.id != null) {
        try {
            if (space.invitations.joinCreated(invite,created)) {
                replace("/char/"+created.uuid)
                return
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { error.explanation() }
    }
    createdCharacter(created.uuid)
}

private data class Setup(val template: CharacterTemplate, val content: CreationContext,val checkpoint:WizardCheckpoint<CreationDraft>)

@Composable
internal fun CreationPage(
    startEdition: GameContext, sources: List<GameSource>, account: Account,
    preparePreview: @Composable () -> Unit,
) {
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
        key(edition.sourceVersionId) { CreationWorkspace(edition, versions, preparePreview) { picked = it.sourceVersionId } }
    }
}

@Composable
private fun CreationWorkspace(
    edition: GameContext, versions: List<GameContext>, preparePreview: @Composable () -> Unit,
    select: (GameContext) -> Unit,
) {
    val space = LocalSpace.current
    val kind = when {
        edition.sourceName.contains("Vampire", true) || edition.version.contains("V20", true) -> "VTM20"
        edition.sourceName.contains("Cyberpunk", true) -> "CYBERPUNK_RED"
        else -> "DND5"
    }
    if (kind == "DND5") preparePreview()
    val templates = rememberRequest(space, edition) {
        val template = space.characters.templates().firstOrNull { it.name == kind }
            ?: throw Problem(404, "Для этой системы пока нет шаблона.")
        template
    }
    Column(Modifier.fillMaxSize()) {
        if (templates.value==null) CreationBar(false)
        Loaded(templates) { template ->
            if (kind=="CYBERPUNK_RED") RedCreator(template,edition)
            else {
                val start=rememberRequest(space,edition,template) {
                    val checkpoint=space.characters.openWizard(CreationDraft(template=kind,version=edition.version,editionId=edition.sourceVersionId))
                    val rules=WireJson.parseToJsonElement(Res.readBytes("files/creation.json").decodeToString()).jsonObject
                    Setup(template,CreationContext(checkpoint.initial,emptyList(),HandbookMetadata(),rules),checkpoint)
                }
                WizardLoaded(start) { setup -> Wizard(setup,edition,space,versions,select,start::retry) }
            }
        }
    }
}

@Composable
private fun ColumnScope.Wizard(
    setup: Setup, edition: GameContext, space: Workspace, versions: List<GameContext>, select: (GameContext) -> Unit, reopen:()->Unit,
) {
    val nav = LocalNav.current
    val action = rememberAction()
    val invitation = LocalCreationInvitation.current
    val engine = LocalSheetEngine.current
    var draft by remember(setup) { mutableStateOf(setup.content.draft) }
    val small = draft.template == "VTM20"
    val changes = remember(setup, space, edition.sourceId) {
        space.catalogue.snapshotChanges(edition.sourceId)
    }
    val resources = rememberRequest(setup) {
        if (small) setup.content else {
            val library = space.catalogue.creationLibrary(edition)
            setup.content.copy(allItems = library.entries.values.toList(), metadata = library.metadata)
        }
    }
    // Keep the previous complete catalogue and the current step on screen while reading.
    LaunchedEffect(changes, resources) {
        if (!small) changes.collect { resources.retry() }
    }
    val source=resources.value ?: setup.content
    val filtered=remember(source,draft.contentSources) { source.copy(draft=draft) }
    val ctx=remember(filtered,draft) { filtered.copy(draft=draft) }
    val stages = wizardStages(ctx)
    val position = stages.indexOfFirst { it.id == draft.step }.coerceAtLeast(0)
    val step = stages[position].id
    val write=rememberWizardWrite(setup.checkpoint,action)
    var rejectedIcon by remember { mutableStateOf<Long?>(null) }
    var reset by remember { mutableStateOf(false) }
    var incomplete by remember { mutableStateOf(false) }
    var notice by remember(setup) { mutableStateOf(emptyList<String>()) }
    val ready = resources.value != null
    val change: (CreationDraft) -> Unit = {
        draft = it
        action.error = null
        write(it)
    }
    fun applyRefresh(result: DraftRefresh) {
        // Commit the same choices that the player inspected, in a single checkpoint.
        notice = result.removed
        change(result.draft)
    }
    LaunchedEffect(resources.value) {
        if (!ready) return@LaunchedEffect
        val refresh = ctx.refreshSelections()
        if (refresh.removed.isNotEmpty()) applyRefresh(refresh)
    }
    val unfinished = remember(ctx, ready) {
        !small && ready && (draft.name.isBlank() || (1..4).any { creationErrors(ctx, it).isNotEmpty() } ||
            equipmentErrors(ctx).isNotEmpty())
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
        val submitted = ctx.draft
        action.run {
            setup.checkpoint.save(submitted)
            if (space.user == null && !preview) {
                nav.loginForWizard(space.characters.prepareLogin(submitted))
                return@run
            }
            val named = if (partial && submitted.name.isBlank()) ctx.copy(draft = submitted.copy(name = "Без имени")) else ctx
            val doc = withContext(Dispatchers.Default) { named.initialDocument(engine) }
            if (preview) {
                val sheet = CharacterSheet(submitted.template, 0, doc, 0, sourceId = edition.sourceId,
                    sourceName = edition.sourceName, sourceVersionId = edition.sourceVersionId,
                    sourceVersion = edition.version, iconImageUrl = submitted.iconUploadId?.let { "/api/storage/images/$it" })
                nav.preview = SheetPreview(SavedSheet(sheet), Library(ctx.metadata, ctx.items))
                nav.go("/chars/preview")
            } else {
                val id = try {
                    setup.checkpoint.create(space.characters,submitted,setup.template.id,edition.sourceVersionId,doc,submitted.iconUploadId,invitation)
                } catch (_: UnavailableCharacterIcon) {
                    rejectedIcon = submitted.iconUploadId
                    return@run
                }
                nav.afterCreation(space,id,invitation)
            }
        }
    }
    val stale by setup.checkpoint.changedElsewhere.collectAsState()
    if (stale) CreationBar(action.busy)
    else CreationBar(action.busy, partial = if (unfinished) ({ incomplete = true }) else null, reset = { reset = true })
    if (!stale) PendingCreation(setup.checkpoint,action) { rejectedIcon=it }
    if (!stale && rejectedIcon != null && rejectedIcon == draft.iconUploadId) {
        ShareConfirmation(
            title = "Иконка недоступна",
            message = "Убрать иконку из черновика? Портрет и все остальные данные сохранятся. Создание нужно будет подтвердить ещё раз.",
            confirmLabel = "Убрать иконку", cancelLabel = "Оставить", close = { rejectedIcon = null },
        ) {
            if (draft.iconUploadId == rejectedIcon) change(draft.copy(iconUploadId = null))
            rejectedIcon = null
        }
    }
    if (reset || incomplete) {
        val clearing = reset
        fun close() { reset = false; incomplete = false }
        WizardConfirmation(
            if (clearing) "Сбросить создание?" else "Создать неполный лист?",
            if (clearing) "Выборы и введённые данные этой редакции будут удалены."
            else "Недостающие данные придётся внести в лист вручную.",
            if (clearing) "Сбросить" else "Создать",::close,destructive=clearing,
        ) {
            if (clearing) {
                notice=emptyList()
                change(CreationDraft(template=draft.template,version=draft.version,editionId=draft.editionId))
            } else finish(true)
        }
    }
    val issue = remember(ctx, step, ready) { if (ready) errors(step).firstOrNull() else null }
    var showCart by remember(step) { mutableStateOf(false) }
    WizardFrame(stages,position,action.busy,if (ready) issue else "Загрузка справочника…",::move,
        back={ if (position==0) nav.back() else move(position-1) },
        finish={ finish(false) },signedIn=space.user!=null,
        preview=if (!small && ready) ({ finish(true,preview=true) }) else null,
        cartCount=if (step==6) draft.cart.sumOf { it["count"].number() } else null,
        showCart={ showCart=true },recover=if (stale) reopen else null) {
        if (!stale) Feedback(action)
        Loaded(resources) { library ->
            if (!small && !stale) for (kind in listOf(PriorWizardKind.ClassicDnd,PriorWizardKind.CompactDnd)) {
                PriorWizardCard(setup.checkpoint,kind,draft,action,
                    convert={ library.priorDndDraft(it,kind==PriorWizardKind.CompactDnd) },facts=library::wizardFacts,
                    editions=versions.associate { it.version to it.sourceVersionId },
                    otherEdition={ version ->
                        val target=versions.singleOrNull { it.version==version }
                        if (target==null) action.error="Редакция $version сейчас недоступна."
                        else action.run { setup.checkpoint.save(draft); select(target) }
                    },
                    summary={ other ->
                        listOf(other.name.ifBlank { "Без имени" },"D&D 5e · "+other.version,
                            wizardStages(library.copy(draft=other)).firstOrNull { it.id==other.step }?.title.orEmpty())
                            .filter { it.isNotBlank() }.joinToString(" · ")
                    },
                ) { draft=it;notice=emptyList();showCart=false }
            }
            if (notice.isNotEmpty()) ShareTile(Modifier.fillMaxWidth()) {
                BookImpact(notice, preview = false)
                ShareTextButton({ notice = emptyList() }) { Text("Понятно") }
            }
            when (step) {
                0 -> VersionAndBooks(ctx, versions, { target ->
                    action.run {
                        setup.checkpoint.save(draft)
                        select(target)
                    }
                }, ::applyRefresh)
                1 -> IllustratedStage(ctx, "race", 8L, if (draft.version == "2024") "Вид" else "Раса",
                    if (draft.version == "2024") "О виде" else "О расе", change) {
                    FamilyBranch(ctx, "subrace", "Разновидность", change)
                    val variants = ctx.raceData.flatMap { it["variants"].arrayValue() }.map { it.jsonObject }
                    if (variants.isNotEmpty()) ShareSection("Вариант") {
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
                    if (!draft.buyEquipment) {
                        Equipment(ctx, change)
                        if (draft.additionalEquipment.isNotEmpty()) ShareSection("Дополнительное снаряжение") {
                            draft.additionalEquipment.forEachIndexed { index,row ->
                                ShareValueRow(row.text("name")+" × "+row.text("count"),"Убрать",onClick={
                                    change(draft.copy(additionalEquipment=draft.additionalEquipment.filterIndexed { i,_ -> i!=index }))
                                })
                            }
                        }
                    }
                }
                3 -> IllustratedStage(ctx, "background", 11L, "Предыстория", "О предыстории", change) {
                    val bg = ctx.item("background")
                    val origin = ctx.originFeat?.takeIf { bg?.data?.get("origin_feat_id").referenceId() != null }
                    if (origin != null) FeatureSummary(listOf(origin), "Черта происхождения")
                    if (bg != null && bg.data.text("feature_desc").isNotBlank())
                        ShareSection(bg.data.text("feature").ifBlank { "Особенность" }) { RichDescription(bg.data.text("feature_desc")) }
                    if (bg != null && draft.version == "2024") {
                        val gold = ctx.backgroundGrants.goldOption
                        val selected = ctx.picked("backgroundGold").firstOrNull() == "yes"
                        ScrollTabs(listOf("Комплект", "$gold зм"), if (selected) 1 else 0) { choice ->
                            change(draft.copy(choices = draft.choices + ("backgroundGold" to listOf(if (choice == 1) "yes" else "no"))))
                        }
                    }
                    DraftChoices(ctx, step, change)
                    if (draft.buyEquipment && draft.version == "2014")
                        ShareHint("Снаряжение и деньги предыстории заменены закупкой за стартовое золото класса.")
                    BackgroundSummary(ctx)
                }
                4 -> Attributes(ctx, change)
                5 -> Persona(ctx, action.busy, change)
                6 -> Shop(ctx, showCart, { showCart = false }, change)
            }
        }
    }
}
