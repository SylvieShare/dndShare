package ru.dndshare.preview.creation

import ru.dndshare.preview.*

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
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

private val stages = listOf("Система", "Происхождение", "Класс", "Предыстория", "Характеристики", "Завершение")
private val types = setOf(8L, 16L, 9L, 17L, 3L, 4L, 5L, 7L, 11L, 1L, 2L, 10L, 12L, 13L, 14L, 18L, 19L)
private data class Setup(val template: CharacterTemplate, val content: CreationContext)

@Composable
internal fun CreationPage(edition: GameContext) {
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
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ShareValueRow("Система", edition.caption(), onClick = { nav.picker = true })
        Loaded(start) { setup ->
            if (kind == "CYBERPUNK_RED") RedCreator(setup.template, edition)
            else Wizard(setup, edition, space)
        }
    }
}

@Composable
private fun ColumnScope.Wizard(setup: Setup, edition: GameContext, space: Workspace) {
    val nav = LocalNav.current
    val action = rememberAction()
    var draft by remember(setup) { mutableStateOf(setup.content.draft) }
    val small = draft.template == "VTM20"
    val step = if (small) 5 else draft.step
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
    val context = remember(resources.value, draft) { (resources.value ?: setup.content).copy(draft = draft) }
    val change: (CreationDraft) -> Unit = {
        draft = it
        nav.creating = it
        action.error = null
    }
    LaunchedEffect(draft, action.busy) {
        if (action.busy) return@LaunchedEffect
        delay(300)
        try { space.characters.saveDraft(draft) } catch (e: Exception) { action.error = e.explanation() }
    }
    if (!small) ShareHint("Шаг ${step + 1} из ${stages.size}")
    ShareHeading(stages[step])
    Box(Modifier.weight(1f).fillMaxWidth()) {
        key(step) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (step == 0) {
                    Display("Кем вы хотите играть?", 30f)
                    ShareHint("Выберите игровую систему и редакцию. Черновики разных редакций хранятся отдельно.")
                    ShareSecondaryButton({ nav.picker = true }) { Text(edition.caption()) }
                }
                if (step == 5 || step == 0) {
                    ShareField(draft.name, { change(draft.copy(name = it)) }, Modifier.fillMaxWidth(),
                        singleLine = true, label = { Text("Имя персонажа") })
                }
                Loaded(resources) {
                    when (step) {
                        1 -> Origin(context, change)
                        2 -> {
                            SelectItem("Класс", "charClass", context, context.catalogue.filter { it.typeId == 9L }, change)
                            if (context.item("charClass")?.data?.get("subclass_level").number(3) == 1) {
                                SelectItem("Подкласс", "subclass", context, context.children("subclass"), change)
                            }
                            ShopSwitch(context, change)
                            if (!draft.buyEquipment) Equipment(context, change)
                        }
                        3 -> SelectItem("Предыстория", "background", context, context.catalogue.filter { it.typeId == 11L }, change)
                        4 -> Attributes(draft, change)
                        5 -> if (!small) {
                            ShareHint(listOfNotNull(context.item("race")?.name, context.item("charClass")?.name,
                                context.item("background")?.name).joinToString(" · "))
                            ShareField(draft.persona["notes"].orEmpty(),
                                { change(draft.copy(persona = draft.persona + ("notes" to it))) },
                                Modifier.fillMaxWidth(), minLines = 3, label = { Text("Заметки") })
                        }
                    }
                    if (step in 1..4) {
                        val choices = remember(context, step) { creationChoices(context, step) }
                        choices.forEach { choice ->
                            val options = choice.options.filter { it.first !in choice.invalidOptions }
                            ChooseRow(choice.title + " · ${choice.count}", options, context.picked(choice.key)) { id ->
                                change(pickCreationChoice(context, choice.key, id, choice.count))
                            }
                        }
                    }
                }
            }
        }
    }
    Feedback(action)
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ShareSecondaryButton({ if (step == 0 || small) nav.back() else change(draft.copy(step = step - 1)) },
            enabled = !action.busy) { Text("Назад") }
        ShareButton({
            action.run {
                val errors = creationErrors(context, step) + if (step == 2) equipmentErrors(context) else emptyList()
                if (errors.isNotEmpty()) throw Problem(400, errors.first())
                if (step < 5) change(draft.copy(step = step + 1))
                else if (space.user == null) {
                    nav.creating = draft
                    space.characters.saveDraft(draft)
                    nav.login()
                } else {
                    if (!small) {
                        for (i in 0..4) {
                            val invalid = creationErrors(context, i) + if (i == 2) equipmentErrors(context) else emptyList()
                            if (invalid.isNotEmpty()) { change(draft.copy(step = i)); throw Problem(400, invalid.first()) }
                        }
                    }
                    val document = withContext(Dispatchers.Default) { assembleCharacter(context) }
                    val id = space.characters.create(setup.template.id, edition.sourceVersionId, document)
                    nav.creating = null
                    try { space.characters.clearDraft(edition.sourceVersionId) } catch (e: Exception) { e.explanation() }
                    nav.go("/char/$id")
                }
            }
        }, Modifier.weight(1f), enabled = step == 0 || resources.value != null, busy = action.busy) {
            Text(if (step < 5) "Далее" else if (space.user == null) "Войти и продолжить" else "Создать персонажа")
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
        val text = plain(selected.data.text("desc"))
        if (text.isNotBlank()) ShareHint(text)
    }
}
