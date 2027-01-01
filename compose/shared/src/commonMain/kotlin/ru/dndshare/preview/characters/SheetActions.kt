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
    var condition by remember { mutableStateOf<DndCondition?>(null) }
    if (!embedded || editor.canEdit) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (!embedded) ShareHeading("Состояния", Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
            if (editor.canEdit) ShareTextButton({ menu = true }, enabled = editor.enabled) {
                Icon(painterResource(if (rows.isEmpty()) Res.drawable.lucide_plus else Res.drawable.lucide_pencil),
                    null, Modifier.size(16.dp))
                Text(if (rows.isEmpty()) " Добавить" else " Изменить список")
            }
        }
    }
    if (sheet.values.dndConditionCount() == 0) ShareHint("Нет активных состояний")
    for ((index,row) in rows.withIndex()) {
        val id = row["effect_id"].referenceId()
        val name = derived.items[id]?.name ?: row.label().ifBlank { "Состояние №$id" }
        val origin = row["source"].objectValue().text("label")
        val concentration = row["concentration"] == JsonPrimitive(true)
        val lifetime = (row["duration"] as? JsonObject)?.let(::statusDurationLabel)
        val detail = listOfNotNull(origin.takeIf { it.isNotBlank() }, "Концентрация".takeIf { concentration }, lifetime)
            .joinToString(" · ")
        val item = derived.items[id]
        val level = row.effectLevel(item)
        var editing by remember(row.text("uid")) { mutableStateOf<JsonObject?>(null) }
        val click = if (editor.canEdit && row.text("uid").isNotBlank()) ({ editing = row }) else null
        StateLine(if (level > 1) "$name ×$level" else name, item?.iconImageUrl, detail, onClick = click)
        editing?.let { original ->
            EffectEditor(name, original, item, sheet.sourceVersionId, editor.enabled && row == original, { editing = null }) { replacement ->
                editor.checked({ editing = null }) { sheet.editEffect(original, replacement, derived.items) }
            }
        }
        val uid = row.text("uid").ifBlank { "status-$id-$index" }
        key(uid) {
            statusMechanic(sheet,derived.items,uid)?.let { EffectPanel(editor,derived,it,close) }
        }
    }
    DndConditionChips(sheet.values, sheet.sourceVersion, showInactive = editor.canEdit,
        open = if (editor.canEdit) ({ condition = it }) else null)
    condition?.let { kind -> key(kind) {
        val current = sheet.values[kind.field]
        val before = remember { current }
        DndConditionEditor(kind,sheet.sourceVersion,before,editor.enabled && before == current,
            close = { condition = null }, feedback = {
                if (before != current) ShareHint("Значение изменилось. Откройте настройки заново.")
            }) { value ->
            editor.checked({ condition = null }) { listOf(kind.patch(value)) }
        }
    } }
    if (menu) StatePicker(editor, derived) { menu = false }
}

@Composable
internal fun HeaderStates(editor: SheetEditor, derived: DndDerivedValues, close: () -> Unit) {
    val count = editor.sheet.values.dndConditionCount()
    ShareEditorPanel(compact = LocalWindow.current == ShareWindow.Phone, close = close,
        title = { MetricTitle(HeaderMetric.States, close, count.toString(), "Активно") }) {
        StatusList(editor, derived, embedded = true, close = close)
    }
}

@Composable
private fun StatePicker(editor: SheetEditor, derived: DndDerivedValues, close: () -> Unit) {
    val sheet = editor.sheet
    val ids = sheet.values["states"].arrayValue().mapNotNull { it.objectValue()["effect_id"].referenceId() }.distinct()
    val context = GameContext(sheet.sourceId, sheet.sourceName, sheet.sourceVersionId ?: 0, sheet.sourceVersion)
    ConditionPicker(context, ids, editor.enabled, close, { count ->
        MetricTitle(HeaderMetric.States, close, count.toString(), "Выбрано")
    }, sources = sheet.data["settings"].objectValue()["contentSources"].objectValue()) { selected, effects ->
        editor.checked(close) { selectedStatusPatches(sheet, selected, derived.items + effects) }
    }
}

private suspend fun statusCatalogue(space: Workspace, sheet: CharacterSheet) = statusCatalogue(space,
    GameContext(sheet.sourceId, sheet.sourceName, sheet.sourceVersionId ?: 0, sheet.sourceVersion),
    sheet.catalogueSources().catalogueScope().allowLegacy)

@Composable
internal fun ActionGroups(
    editor: SheetEditor, derived: DndDerivedValues, actions: List<FeatureAction>, add: () -> Unit,
) {
    ShareTile(Modifier.fillMaxWidth(),color=Share.colors.surface,padding=PaddingValues(12.dp),gap=6.dp) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Kicker("Свои действия") }
            if (editor.canEdit) ShareIconButton(add,Modifier.size(32.dp),enabled=editor.enabled) {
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
    menuAction:FeatureAction=action,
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
            if (editor.owner && !inlineEdit) ActionRollMenu(menuAction)
            action.resource?.let { RecoveryIcons(derived, listOf(it)) }
            if (action.manualIndex!=null && editor.canEdit && !inlineEdit) ShareIconButton({ editing=true },
                Modifier.size(34.dp),enabled=editor.enabled) {
                Icon(painterResource(Res.drawable.lucide_pencil),"Изменить "+action.title,Modifier.size(15.dp))
            }
        }
        if (!showHeader && editor.owner && !inlineEdit) ActionRollMenu(menuAction,withLabel=true)
        val manual = action.manualIndex != null && editor.canEdit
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
                    RichDescription(action.description,derived.descriptionContext(),action.feature?.item,action.title)
                }
            }
        }
        for (requirement in action.definition["requirements"].arrayValue()) {
            val text = (requirement as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (text.isNotBlank()) ShareHint(text)
        }
        val cost = action.resourceCost
        if (cost > 0) ShareHint("Расход · $cost")
        if (showResource) action.resource?.let { resource ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { ChargeRow(editor, derived, resource, action.title) }
                if (resource.title.equals(action.title, ignoreCase = true) && (resource.total <= 30 || !editor.canEdit))
                    ShareHint("${resource.value} / ${resource.total}")
            }
        }
        if (editor.canEdit) {
            action.definition["menu_effects"].arrayValue().forEachIndexed { index, raw ->
                val effect = raw.objectValue()
                if (effect.text("kind") == "adjust_counter") {
                    val key = effect.text("key").ifBlank { effect.text("value_id") + ":" + effect.text("counter_key") + ":" + index }
                    ShareSecondaryButton({
                        val metadata=listOf(action.counterEvent(key,effect)).eventMetadata(editor.eventSession)
                        editor.checked({},metadata=metadata) { featureActionPatches(sheet, action.key, buildJsonObject {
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
                        val entry=sheet.values["weapon"].arrayValue().map { it.objectValue() }.first { it.text("uid")==uid }
                        val metadata=listOf(action.targetEvent(entry,derived.items)).eventMetadata(editor.eventSession)
                        editor.checked({},metadata=metadata) { featureActionPatches(sheet, action.key, buildJsonObject {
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
