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

private val types = setOf(8L, 16L, 9L, 17L, 3L, 4L, 5L, 7L, 11L, 1L, 2L, 10L, 12L, 13L, 14L, 18L, 19L)
private data class Setup(val template: CharacterTemplate, val content: CreationContext)

@Composable
internal fun CreationPage(startEdition: GameContext, sources: List<GameSource>) {
    var picked by rememberSaveable(startEdition.sourceVersionId) { mutableLongStateOf(startEdition.sourceVersionId) }
    val versions = sources.firstOrNull { it.id == startEdition.sourceId }?.let { source ->
        source.versions.map { source.context(it) }
    }.orEmpty().ifEmpty { listOf(startEdition) }
    val edition = versions.firstOrNull { it.sourceVersionId == picked } ?: startEdition
    key(edition.sourceVersionId) { CreationWorkspace(edition, versions) { picked = it.sourceVersionId } }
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
        val saved = nav.creating?.takeIf { it.editionId == edition.sourceVersionId }
            ?: space.characters.draft(edition.sourceVersionId)
        val draft = saved ?: CreationDraft(template = kind, version = edition.version, editionId = edition.sourceVersionId)
        val rules = WireJson.parseToJsonElement(Res.readBytes("files/creation.json").decodeToString()).jsonObject
        Setup(template, CreationContext(draft, emptyList(), HandbookMetadata(), rules))
    }
    Column(Modifier.fillMaxSize()) {
        if (start.value == null) CreationBar(false)
        Loaded(start) { setup ->
            if (kind == "CYBERPUNK_RED") {
                CreationBar(false)
                ShareValueRow("Система", edition.caption(), onClick = { nav.picker = true })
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
            val library = space.catalogue.offline(edition.sourceId)
            if (library != null) {
                val rows = library.filter(edition.sourceVersionId, null, "")
                setup.content.copy(allItems = rows, metadata = library.metadata)
            } else coroutineScope {
                val metadata = async { space.catalogue.metadata(edition) }
                val rows = space.catalogue.families(edition, types)
                setup.content.copy(allItems = rows, metadata = metadata.await())
            }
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
    val ready = resources.value != null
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
        6 -> if (cartCopper(ctx) > draft.wealth?.get("gold").number() * 100) listOf("Недостаточно золота.") else emptyList()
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
            space.characters.saveDraft(draft)
            if (space.user == null && !preview) {
                nav.login()
                return@run
            }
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
                    val clean = CreationDraft(template = draft.template, version = draft.version, editionId = draft.editionId)
                    action.run { space.characters.clearDraft(draft.editionId); change(clean) }
                } else finish(true)
            }, destructive = clearing) { Text(if (clearing) "Сбросить" else "Создать") } },
            dismissButton = { ShareTextButton(::close) { Text("Отмена") } },
        )
    }
    val canAdvance = ready && (step == 0 || step == 6 || (step != 5 && errors(step).isEmpty()))
    WizardFrame(stages, position, if (canAdvance) position + 1 else position, action.busy, ::move,
        footer = {
            ShareSecondaryButton({ if (position == 0) nav.back() else move(position - 1) },
                enabled = !action.busy) { Text(if (position == 0) "Отмена" else "Назад") }
            Spacer(Modifier.weight(1f))
            if (step == 5 && !small) {
                ShareTextButton({ finish(true, preview = true) }, enabled = ready && !action.busy) { Text("Предпросмотр") }
            }
            ShareButton({
                if (step == 5) finish(false) else move(position + 1)
            }, enabled = ready, busy = action.busy) {
                Text(if (step != 5) "Далее" else if (space.user == null) "Войти" else "Создать")
            }
        }) {
        Feedback(action)
        Loaded(resources) {
            when (step) {
                0 -> VersionAndBooks(ctx, versions, { target ->
                    action.run {
                        space.characters.saveDraft(draft)
                        select(target)
                    }
                }, change)
                1 -> Origin(ctx, change)
                2 -> {
                    SelectItem("Класс", "charClass", ctx, ctx.catalogue.filter { it.typeId == 9L }, change)
                    if (ctx.item("charClass")?.data?.get("subclass_level").number(3) == 1) {
                        SelectItem("Подкласс", "subclass", ctx, ctx.children("subclass"), change)
                    }
                    ShopSwitch(ctx, change)
                    if (!draft.buyEquipment) Equipment(ctx, change)
                }
                3 -> {
                    SelectItem("Предыстория", "background", ctx, ctx.catalogue.filter { it.typeId == 11L }, change)
                    val bg = ctx.item("background")
                    if (bg != null && draft.version == "2024") {
                        val gold = bg.data["starting_gold"].number(50)
                        val selected = ctx.picked("backgroundGold").firstOrNull() == "yes"
                        ScrollTabs(listOf("Комплект", "$gold зм"), if (selected) 1 else 0) { choice ->
                            change(draft.copy(choices = draft.choices + ("backgroundGold" to listOf(if (choice == 1) "yes" else "no"))))
                        }
                    }
                }
                4 -> Attributes(ctx, change)
                5 -> Persona(ctx, action.busy, change)
                6 -> Shop(ctx, change)
            }
            if (step in 1..4) {
                val choices = remember(ctx, step) { creationChoices(ctx, step) }
                choices.forEach { choice ->
                    val options = choice.options.filter { it.first !in choice.invalidOptions }
                    ChooseRow(choice.title + " · ${choice.count}", options, ctx.picked(choice.key)) { id ->
                        change(pickCreationChoice(ctx, choice.key, id, choice.count))
                    }
                }
            }
        }
    }
}

@Composable
private fun Origin(context: CreationContext, change: (CreationDraft) -> Unit) {
    SelectItem("Происхождение", "race", context, context.catalogue.filter { it.typeId == 8L }, change)
    SelectItem("Разновидность", "subrace", context, context.children("subrace"), change)
    val variants = context.raceData.flatMap { it["variants"].arrayValue() }.map { it.jsonObject }
    if (variants.isNotEmpty()) ChooseRow("Вариант", variants.map { it.text("value") to it.label() },
        listOf(context.draft.raceVariant)) { change(chooseCreationVariant(context, it)) }
}

@Composable
private fun SelectItem(label: String, key: String, context: CreationContext, rows: List<CatalogueItem>, change: (CreationDraft) -> Unit) {
    if (rows.isEmpty()) return
    val selected = context.item(key)
    ChooseRow(label, rows.map { it.id.toString() to it.name }, listOfNotNull(selected?.id?.toString())) {
        change(chooseCreationItem(context, key, it.toLong()))
    }
    if (selected != null) {
        val text = selected.data.text("desc")
        if (text.isNotBlank()) RichDescription(text)
    }
}
