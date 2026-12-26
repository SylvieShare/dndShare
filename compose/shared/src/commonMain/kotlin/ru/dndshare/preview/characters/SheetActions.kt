package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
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
    val rows = sheet.values["states"].arrayValue().filterIsInstance<JsonObject>()
    var menu by remember { mutableStateOf(false) }
    if (!embedded || editor.owner) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (!embedded) ShareHeading("Состояния", Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
            if (editor.owner) ShareTextButton({ menu = true }, enabled = editor.enabled) {
                Icon(painterResource(if (rows.isEmpty()) Res.drawable.lucide_plus else Res.drawable.lucide_pencil),
                    null, Modifier.size(16.dp))
                Text(if (rows.isEmpty()) " Добавить" else " Изменить список")
            }
        }
    }
    if (rows.isEmpty()) ShareHint("Нет активных состояний")
    for ((index,row) in rows.withIndex()) {
        val id = row["effect_id"].referenceId()
        val name = derived.items[id]?.name ?: row.label().ifBlank { "Состояние №$id" }
        val origin = row["source"].objectValue().text("label")
        val concentration = row["concentration"] == JsonPrimitive(true)
        val lifetime = (row["duration"] as? JsonObject)?.let(::statusDurationLabel)
        val detail = listOfNotNull(origin.takeIf { it.isNotBlank() }, "Концентрация".takeIf { concentration }, lifetime)
            .joinToString(" · ")
        StateLine(name, derived.items[id]?.iconImageUrl, detail)
        val uid = row.text("uid").ifBlank { "status-$id-$index" }
        key(uid) {
            statusMechanic(sheet,derived.items,uid)?.let { EffectPanel(editor,derived,it,close) }
        }
    }
    if (menu) StatePicker(editor, derived) { menu = false }
}

@Composable
internal fun HeaderStates(editor: SheetEditor, derived: DndDerivedValues, close: () -> Unit) {
    val count = editor.sheet.values["states"].arrayValue().size
    val startWithPicker = remember { editor.owner && count == 0 }
    if (startWithPicker && editor.owner) {
        StatePicker(editor, derived, close)
        return
    }
    ShareEditorPanel(compact = LocalWindow.current == ShareWindow.Phone, close = close,
        title = { MetricTitle(HeaderMetric.States, close, count.toString(), "Активно") }) {
        StatusList(editor, derived, embedded = true, close = close)
    }
}

@Composable
private fun StateLine(name: String, image: String?, detail: String = "", selected: Boolean = false,
    onClick: (() -> Unit)? = null) {
    ShareTile(Modifier.fillMaxWidth(), onClick = onClick, selected = selected,
        color = Share.colors.raised, padding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 38.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!image.isNullOrBlank()) Artwork(image, name, Modifier.size(32.dp), handbook = true, fit = true)
            else Icon(painterResource(Res.drawable.lucide_activity), null, Modifier.size(24.dp), tint = Share.colors.highlight)
            Column(Modifier.weight(1f)) {
                ShareTitle(name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                if (detail.isNotEmpty()) ShareHint(detail)
            }
            if (onClick != null) ShareCheckbox(selected, null)
        }
    }
}

@Composable
private fun StatePicker(editor: SheetEditor, derived: DndDerivedValues, close: () -> Unit) {
    val space = LocalSpace.current
    val sheet = editor.sheet
    val ids = sheet.values["states"].arrayValue().mapNotNull { it.objectValue()["effect_id"].referenceId() }.distinct()
    var selected by remember(ids) { mutableStateOf(ids) }
    var search by remember { mutableStateOf("") }
    val request = rememberRequest(sheet.sourceVersionId) { statusCatalogue(space, sheet) }
    ShareEditorPanel(compact = LocalWindow.current == ShareWindow.Phone, close = close, scrollable = false,
        title = { MetricTitle(HeaderMetric.States, close, selected.size.toString(), "Выбрано") },
        actions = {
            ShareEditorActions("Отмена", "Применить", request.value != null &&
                selected.toSet() != ids.toSet() && editor.enabled, close) {
                val effects = request.value ?: return@ShareEditorActions
                editor.checked(close) { selectedStatusPatches(sheet, selected, derived.items + effects) }
            }
        }) {
        SearchField(search, "Найти состояние") { search = it }
        Loaded(request) { effects ->
            val filtered = effects.values.filter { it.name.contains(search.trim(), true) }
                .sortedByDescending { it.id in ids }
            if (filtered.isEmpty()) ShareHint(if (search.isBlank()) "В справочнике нет состояний" else "Ничего не найдено")
            androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(filtered.size, key = { filtered[it].id }) { index ->
                    val effect = filtered[index]
                    val active = effect.id in selected
                    StateLine(effect.name, effect.iconImageUrl, selected = active) {
                        selected = if (active) selected - effect.id else selected + effect.id
                    }
                }
            }
        }
    }
}

private suspend fun statusCatalogue(space: Workspace, sheet: CharacterSheet): Map<Long, CatalogueItem> {
    val version = sheet.sourceVersionId ?: throw Problem(400, "Не определена редакция листа.")
    val context = GameContext(sheet.sourceId, sheet.sourceName, version, sheet.sourceVersion)
    return (space.catalogue.offline(sheet.sourceId)?.filter(version, 15, "")
        ?: space.catalogue.families(context, setOf(15L))).associateBy { it.id }
}

@Composable
internal fun FeatureControls(editor: SheetEditor, derived: DndDerivedValues, resources: List<ResourceControl>) {
    val sheet = editor.sheet
    val widgets = remember(sheet, derived) { featureWidgets(sheet, derived.items, resources) }
    for (widget in widgets) {
        ShareTile(Modifier.fillMaxWidth()) {
            ShareValueRow(widget.title, widget.value, filled = widget.active)
            widget.notes.forEach { ShareHint(it.title + " · " + it.value) }
            widget.resource?.let { ChargeRow(editor,derived,it) }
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
internal fun ActionGroups(
    editor: SheetEditor, derived: DndDerivedValues, actions: List<FeatureAction>, add: () -> Unit,
) {
    ShareTile(Modifier.fillMaxWidth(),color=Share.colors.surface,padding=PaddingValues(12.dp),gap=6.dp) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Kicker("Свои действия") }
            if (editor.owner) ShareIconButton(add,Modifier.size(32.dp),enabled=editor.enabled) {
                Icon(painterResource(Res.drawable.lucide_plus),"Своё действие",Modifier.size(18.dp),tint=Share.colors.highlight)
            }
        }
        for ((key, title) in featureActionTypes) {
            val group = actions.filter { it.type == key }
            if (group.isEmpty()) continue
            val (icon, tint) = actionTiming(key)
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Icon(painterResource(icon), null, Modifier.size(15.dp), tint)
                Text(title.uppercase(),color=tint,fontSize=11.sp,fontWeight=FontWeight.Bold)
                HorizontalDivider(Modifier.weight(1f),color=tint.copy(alpha=.32f))
            }
            group.forEach { action -> key(action.key) { ActionCard(editor,action,derived,tint) } }
        }
    }
}

@Composable
internal fun ActionCard(
    editor: SheetEditor, action: FeatureAction, derived: DndDerivedValues, tint: Color,
    embedded: Boolean = false, showResource: Boolean = true, showHeader: Boolean = true,
) {
    val sheet = editor.sheet
    var editing by remember { mutableStateOf(false) }
    var inlineEdit by remember { mutableStateOf(false) }
    val space = LocalSpace.current
    Column(Modifier.fillMaxWidth().drawBehind {
        val x = 1.dp.toPx()
        drawLine(tint, Offset(x, 6.dp.toPx()), Offset(x, size.height - 6.dp.toPx()), 2.dp.toPx())
    }.padding(start=12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        if (showHeader) Row(verticalAlignment=Alignment.CenterVertically) {
            val image = if (embedded) null else action.feature?.item?.iconImageUrl
            if (image.isNullOrBlank()) {
                Icon(painterResource(actionTiming(action.type).first), null, Modifier.size(21.dp), tint)
            } else Artwork(image, action.title, Modifier.size(34.dp), handbook = true, fit = true)
            Spacer(Modifier.width(7.dp))
            Column(Modifier.weight(1f)) {
                if (embedded) Text(action.type.actionLabel(), fontSize = 11.sp, color = tint, fontWeight = FontWeight.Bold)
                if (!embedded || action.title != action.feature?.item?.name)
                    Text(action.title, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 18.sp)
            }
            action.resource?.let { RecoveryIcons(derived, listOf(it)) }
            if (action.manualIndex!=null && editor.owner && !inlineEdit) ShareIconButton({ editing=true },
                Modifier.size(34.dp),enabled=editor.enabled) {
                Icon(painterResource(Res.drawable.lucide_pencil),"Изменить "+action.title,Modifier.size(15.dp))
            }
        }
        val manual = action.manualIndex != null && editor.owner
        if (!showHeader && !embedded && (manual || action.resource != null)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                action.resource?.let { RecoveryIcons(derived, listOf(it)) }
                if (manual && !inlineEdit) ShareTextButton({ editing = true }, enabled = editor.enabled) {
                    Icon(painterResource(Res.drawable.lucide_pencil), null, Modifier.size(15.dp))
                    Text(" Изменить")
                }
            }
        }
        if (inlineEdit && manual) {
            var draft by remember { mutableStateOf(action.description) }
            val original = remember { action.definition }
            DescriptionField(draft, "Описание", enabled = editor.enabled) { draft = it }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                ShareTextButton({ inlineEdit = false }) { Text("Отмена") }
                ShareButton({
                    editor.checked({ inlineEdit = false }) {
                        val rows = sheet.values["actions"].arrayValue().toMutableList()
                        val index = requireNotNull(action.manualIndex)
                        require(rows.getOrNull(index) == original) { "Действие изменилось. Откройте его заново." }
                        rows[index] = JsonObject(original + ("description" to JsonPrimitive(draft)))
                        listOf(SheetPatch(path = sheetPath("values", "actions"), value = JsonArray(rows)))
                    }
                }, enabled = editor.enabled && draft != original.text("description")) { Text("Готово") }
            }
        } else if (action.description.isNotBlank() || manual) {
            Column(Modifier.fillMaxWidth().clickable(enabled = manual && editor.enabled,
                onClickLabel = "Изменить описание") { inlineEdit = true }.padding(vertical = 3.dp)) {
                if (action.description.isBlank()) ShareHint("Добавить описание")
                else CompositionLocalProvider(LocalReadingStyle provides MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp, lineHeight = 20.sp, color = Share.colors.secondary)) {
                    RichDescription(action.description, derived.descriptionContext())
                }
            }
        }
        for (requirement in action.definition["requirements"].arrayValue()) {
            val text = (requirement as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (text.isNotBlank()) ShareHint(text)
        }
        val cost = action.definition["resource_cost"].number()
        if (cost > 0) ShareHint("Расход · $cost")
        if (showResource) action.resource?.let { resource ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { ChargeRow(editor, derived, resource, action.title) }
                if (resource.title.equals(action.title, ignoreCase = true) && (resource.total <= 30 || !editor.owner))
                    ShareHint("${resource.value} / ${resource.total}")
            }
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
internal fun ManualAction(editor: SheetEditor, previous: FeatureAction? = null, close: () -> Unit) {
    var name by remember { mutableStateOf(previous?.title.orEmpty()) }
    var description by remember { mutableStateOf(previous?.description.orEmpty()) }
    var kind by remember { mutableStateOf(previous?.type ?: "action") }
    var removing by remember { mutableStateOf(false) }
    val original = remember { previous?.definition }
    fun commit(remove: Boolean) {
        editor.checked(close) {
            val rows = editor.sheet.values["actions"].arrayValue().toMutableList()
            val index = previous?.manualIndex
            if (index != null) require(rows.getOrNull(index) == original) { "Действие изменилось. Откройте его заново." }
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
    }
    FormDialog(onDismissRequest = close, scrollable = true,
        title = { ShareHeading(if (removing) "Удалить действие?" else "Своё действие") },
        text = {
            if (removing) Text(name) else Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
