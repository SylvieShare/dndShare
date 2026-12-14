package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*
import kotlin.uuid.Uuid

@Composable
internal fun StatusList(editor: SheetEditor, derived: DndDerivedValues,embedded: Boolean=false,close: () -> Unit = {}) {
    val sheet = editor.sheet
    val space = LocalSpace.current
    val rows = sheet.values["states"].arrayValue().filterIsInstance<JsonObject>()
    val ids = rows.mapNotNull { it["effect_id"].referenceId() }.distinct()
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        if (!embedded) ShareHeading("Состояния", Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
        if (editor.owner) ShareTextButton({ menu = true }, enabled = editor.enabled) { Text("Изменить") }
    }
    if (rows.isEmpty()) ShareHint("Нет активных состояний")
    for ((index,row) in rows.withIndex()) {
        val id = row["effect_id"].referenceId()
        val name = derived.items[id]?.name ?: row.label().ifBlank { "Состояние №$id" }
        val origin = row["source"].objectValue().text("label")
        val concentration = row["concentration"] == JsonPrimitive(true)
        val lifetime = (row["duration"] as? JsonObject)?.let(::statusDurationLabel)
        ShareValueRow(name, listOfNotNull(origin.takeIf { it.isNotBlank() }, "Концентрация".takeIf { concentration },lifetime)
            .joinToString(" · "), filled = true)
        val uid = row.text("uid").ifBlank { "status-$id-$index" }
        key(uid) {
            statusMechanic(sheet,derived.items,uid)?.let { EffectPanel(editor,derived,it,close) }
        }
    }
    if (!menu) return
    var selected by remember(ids) { mutableStateOf(ids) }
    var search by remember { mutableStateOf("") }
    val request = rememberRequest(sheet.sourceVersionId) { statusCatalogue(space, sheet) }
    ShareDialog(
        onDismissRequest = { menu = false },
        title = { ShareHeading("Состояния и эффекты") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SearchField(search, "Найти состояние") { search = it }
                Loaded(request) { effects ->
                    Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val filtered = effects.values.filter { it.name.contains(search.trim(), true) }
                        if (filtered.isEmpty()) ShareHint("Ничего не найдено")
                        for (effect in filtered) {
                            val active = effect.id in selected
                            ShareValueRow(effect.name, if (active) "Выбрано" else "Добавить", filled = active, onClick = {
                                selected = if (active) selected - effect.id else selected + effect.id
                            })
                        }
                    }
                }
            }
        },
        confirmButton = {
            ShareButton({
                val effects = request.value ?: return@ShareButton
                editor.edit { selectedStatusPatches(sheet, selected, derived.items + effects) }
                menu = false
            }, enabled = request.value != null && selected != ids && editor.enabled) { Text("Применить") }
        },
        dismissButton = { ShareTextButton({ menu = false }) { Text("Отмена") } },
    )
}

private suspend fun statusCatalogue(space: Workspace, sheet: CharacterSheet): Map<Long, CatalogueItem> {
    val version = sheet.sourceVersionId ?: throw Problem(400, "Не определена редакция листа.")
    val context = GameContext(sheet.sourceId, sheet.sourceName, version, sheet.sourceVersion)
    return (space.catalogue.offline(sheet.sourceId)?.filter(version, 15, "")
        ?: space.catalogue.families(context, setOf(15L))).associateBy { it.id }
}

@Composable
internal fun FeatureControls(editor: SheetEditor, derived: DndDerivedValues) {
    val sheet = editor.sheet
    val widgets = remember(sheet, derived) { featureWidgets(sheet, derived.items) }
    for (widget in widgets) {
        ShareTile(Modifier.fillMaxWidth()) {
            ShareValueRow(widget.title, widget.value, filled = widget.active)
            widget.notes.forEach { ShareHint(it.title + " · " + it.value) }
            if (widget.kind == "toggle") {
                if (!widget.active && widget.unavailable.isNotBlank()) ShareHint(widget.unavailable)
                if (editor.owner) ShareSecondaryButton({
                    editor.edit { featureWidgetPatches(sheet, widget.key, derived.items) }
                }, enabled = editor.enabled && (widget.active || widget.unavailable.isBlank())) {
                    Text(if (widget.active) "Отключить" else "Активировать")
                }
            }
        }
    }
}

@Composable
internal fun ActionGroups(editor: SheetEditor, derived: DndDerivedValues) {
    val actions = remember(editor.sheet, derived) { featureActions(editor.sheet, derived.items) }
    var manual by remember { mutableStateOf(false) }
    if (editor.owner) {
        ShareSecondaryButton({ manual = true }, enabled = editor.enabled) { Text("Своё действие") }
        if (manual) ManualAction(editor) { manual = false }
    }
    for ((key, title) in featureActionTypes) {
        val group = actions.filter { it.type == key }
        if (group.isEmpty()) continue
        SectionHeading(title, group.size)
        group.forEach { action -> key(action.key) { ActionCard(editor, action, derived) } }
    }
}

@Composable
private fun ActionCard(editor: SheetEditor, action: FeatureAction, derived: DndDerivedValues) {
    val sheet = editor.sheet
    var editing by remember { mutableStateOf(false) }
    val desktop = LocalWindow.current == ShareWindow.Desktop
    var expanded by remember { mutableStateOf(desktop && action.description.length in 1..96) }
    val space = LocalSpace.current
    ShareTile(Modifier.fillMaxWidth(),gap = 4.dp,padding = PaddingValues(12.dp)) {
        Text(action.title,fontWeight = FontWeight.Bold)
        if (expanded) RichDescription(action.description)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (action.manualIndex != null && editor.owner) {
                ShareTextButton({ editing = true },enabled = editor.enabled) { Text("Изменить") }
            }
            if (action.description.isNotBlank()) ShareTextButton({ expanded = !expanded }) {
                Text(if (expanded) "Свернуть" else "Описание")
            }
        }
        action.resource?.let { resource ->
            if (editor.enabled) Counter(resource.title, resource.value, 0..resource.total.coerceAtLeast(0)) {
                editor.edit { resourceChangePatches(sheet, resource, it, derived.items) }
            } else ShareValueRow(resource.title, "${resource.value} / ${resource.total}")
        }
        if (editor.owner) {
            action.definition["menu_effects"].arrayValue().forEachIndexed { index, raw ->
                val effect = raw.objectValue()
                if (effect.text("kind") == "adjust_counter") {
                    val key = effect.text("key").ifBlank { effect.text("value_id") + ":" + effect.text("counter_key") + ":" + index }
                    ShareSecondaryButton({
                        editor.edit { featureActionPatches(sheet, action.key, buildJsonObject {
                            put("operation","effect"); put("effectKey", key)
                        }, derived.items) }
                    }, enabled = editor.enabled) { Text(effect.text("label").ifBlank { "Применить" }) }
                }
            }
            if (action.definition.text("target_kind") == "weapon") {
                val status = rememberRequest(sheet.sourceVersionId) { statusCatalogue(space, sheet) }
                Loaded(status) { effects ->
                    val options = sheet.values["weapon"].arrayValue().mapNotNull { raw ->
                        val entry = raw.objectValue()
                        val uid = entry.text("uid").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        uid to (resolveWeapon(entry, derived.items)?.name ?: "Оружие")
                    }
                    if (options.isEmpty()) ShareHint("Нет доступных целей")
                    else ChooseRow("Применить к предмету", options, emptyList()) { uid ->
                        editor.edit { featureActionPatches(sheet, action.key, buildJsonObject {
                            put("operation","target"); put("targetUid", uid)
                        }, derived.items + effects) }
                    }
                }
            }
        }
    }
    if (editing) ManualAction(editor, action) { editing = false }
}

@Composable
private fun ManualAction(editor: SheetEditor, previous: FeatureAction? = null, close: () -> Unit) {
    var name by remember { mutableStateOf(previous?.title.orEmpty()) }
    var description by remember { mutableStateOf(previous?.description.orEmpty()) }
    var kind by remember { mutableStateOf(previous?.type ?: "action") }
    var removing by remember { mutableStateOf(false) }
    fun commit(remove: Boolean) {
        editor.edit {
            val rows = editor.sheet.values["actions"].arrayValue().toMutableList()
            val index = previous?.manualIndex
            if (remove) rows.removeAt(requireNotNull(index)) else {
                val next = buildJsonObject {
                    previous?.definition?.forEach { (key, value) -> put(key, value) }
                    put("uid", previous?.definition?.text("uid")?.takeIf { it.isNotBlank() } ?: Uuid.random().toString())
                    put("title", name.trim())
                    put("action_type", kind)
                    put("description", description)
                }
                if (index != null) rows[index] = next else rows.add(next)
            }
            listOf(SheetPatch(path = sheetPath("values", "actions"), value = JsonArray(rows)))
        }
        close()
    }
    ShareDialog(onDismissRequest = close,
        title = { ShareHeading(if (removing) "Удалить действие?" else "Своё действие") },
        text = {
            if (removing) Text(name) else Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ShareLabeledField(name, { name = it.take(160) }, "Название")
                ChooseRow("Тип", featureActionTypes.toList(), listOf(kind)) { kind = it }
                DescriptionField(description,"Описание") { description=it }
                if (previous != null) ShareTextButton({ removing = true }) { Text("Удалить") }
            }
        },
        confirmButton = { ShareButton({ commit(removing) }, enabled = editor.enabled && (removing || name.isNotBlank()),
            destructive = removing) { Text(if (removing) "Удалить" else "Сохранить") } },
        dismissButton = { ShareTextButton(close) { Text("Отмена") } })
}

@Composable
internal fun InitiativePanel(editor: SheetEditor, derived: DndDerivedValues, close: () -> Unit) {
    val raw = editor.sheet.values["initiative"]
    val data = raw.objectValue()
    val bonus = derived.initiativeScore()
    val base = if (raw is JsonPrimitive) raw.number() else data["base"].number()
    val useDex = data["use_dex"] == JsonPrimitive(true)
    fun update(field: String, value: JsonElement) {
        val normalized = if (raw is JsonObject) data else buildJsonObject { put("base", base) }
        editor.set(listOf("initiative"), JsonObject(normalized + (field to value)))
    }
    ShareValueRow("Бонус инициативы", signed(bonus))
    if (editor.owner) {
        Counter("Базовое значение", base, -99..99) { update("base", JsonPrimitive(it)) }
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Прибавлять Ловкость", Modifier.weight(1f))
            ShareSwitch(useDex, { update("use_dex", JsonPrimitive(it)) }, enabled = editor.enabled)
        }
    }
    ShareButton({
        close()
        editor.rolls.prompt(SheetRollRequest("Инициатива", kind = "initiative", ability = 2, bonus = bonus))
    },enabled = !editor.rolls.pending) { Text("Бросить инициативу") }
}
