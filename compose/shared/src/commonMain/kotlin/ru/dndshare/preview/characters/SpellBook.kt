package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.unit.Dp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal class SpellPage(
    val id: String,val editor: SheetEditor,val derived: DndDerivedValues,val api: SheetApplications,
    val action: Action,val inSession:Boolean,
    val calculations:Map<String,CastingScore>,
) {
    val sheet get() = editor.sheet
    val enabled get() = editor.enabled && !action.busy && !editor.saved.pending
    fun perform(complete: () -> Unit = {}, job: suspend () -> ApplicationReceipt) =
        editor.applyToSheet(api,action,complete,job)
}

@Composable
internal fun Spells(id: String,editor: SheetEditor,derived: DndDerivedValues,inSession:Boolean, selected: Boolean) {
    val api = LocalSpace.current.applications
    val action = rememberAction()
    val scores=if (derived.missingEffects) emptyMap() else requireNotNull(derived.calculated).spells
    val page=SpellPage(id,editor,derived,api,action,inSession,scores)
    val book = editor.sheet.values["spells"].objectValue()
    val tabs = book["tabs"].arrayValue().map { it.objectValue() }
    val grants = book["grants"].arrayValue().map { it.objectValue() }
    // The pager may compose the spellbook during a swipe from stats to weapons.
    // Keep local cards available, but only the selected book owns a live request.
    val held = if (selected && editor.owner && !LocalOffline.current) {
        val request = rememberRequest(api,id,editor.rolls.applicationUpdate) { api.concentration(id) }
        val revision = editor.rolls.concentrationRevision
        var seen by remember(request) { mutableIntStateOf(revision) }
        LaunchedEffect(request,revision) {
            if (seen != revision) request.retry()
            seen = revision
        }
        request
    } else null
    val focus=held?.value?.text("id")?.takeIf { it.isNotBlank() }
    DisposableEffect(editor.rolls,focus) {
        if (focus!=null) editor.rolls.visibleConcentration=focus
        onDispose {
            if (focus!=null && editor.rolls.visibleConcentration==focus) editor.rolls.visibleConcentration=null
        }
    }
    val pools = book["slot_pools"].objectValue()
    var editSlots by remember { mutableStateOf(false) }
    var addTab by remember { mutableStateOf(false) }
    if (editSlots) PoolEditor(page) { editSlots = false }
    if (addTab) BookEditor(page, null) { addTab = false }
    val assigned = tabs.map { it.text("key") }.toSet()
    var bookKey by rememberSaveable(id) { mutableStateOf("") }
    val active = tabs.indexOfFirst { it.text("key") == bookKey }.coerceAtLeast(0)
    val other = grants.filterNot { it.text("tab_key") in assigned }
    val tab = tabs.getOrNull(active)
    val key = tab?.text("key")
    val motion = Modifier.sharePageTransition(key, active)
    var panel by remember(id, key) { mutableStateOf("") }
    if (tab != null && panel == "add") BookSearch(page,tab) { panel = "" }
    if (tab != null && panel == "adjust") BookEditor(page,tab) { panel = "" }
    SheetListPage {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val width = maxWidth
            val columns = ((width + 8.dp) / (SpellCardMinWidth + 8.dp)).toInt().coerceAtLeast(1)
            val drag = remember(id, tab, columns) { SpellDragState() }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 16.dp)) {
                item("header") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SpellHeader(page, selected, held, pools) { editSlots = true }
                        if (other.isNotEmpty()) ShareHeading("Врождённая магия и дары")
                    }
                }
                spellGroups(page, other, null, held?.value, columns, width, drag, Modifier)
                item("books") {
                    Column(Modifier.padding(top = 12.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        BookTabs(page, tabs, active, { bookKey = tabs[it].text("key") }) { addTab = true }
                        if (tabs.isEmpty()) ShareHint(if (editor.canEdit) "Создай вкладку магии, чтобы добавлять заклинания." else "Нет книг заклинаний")
                    }
                }
                if (tab != null) {
                    val own = tab["spells"].arrayValue().map { it.objectValue() }
                    val entries = own + grants.filter { it.text("tab_key") == key }
                    item("caster:$key") {
                        Column(Modifier.fillMaxWidth().padding(top = 12.dp).then(motion), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            CasterSummary(page, tab) { panel = "adjust" }
                            if (tab.text("mode") in setOf("prepared", "spellbook") && own.isNotEmpty()) {
                                PreparedCounts(own, derived, spellBookRules(editor.sheet,tab,derived.items)?.preparedLimit)
                            }
                            if (entries.isEmpty()) ShareHint("Нет заклинаний")
                        }
                    }
                    spellGroups(page, entries, tab, held?.value, columns, width, drag, motion)
                    if (editor.canEdit && !key.isNullOrBlank()) item("add:$key") {
                        ShareSecondaryButton({ panel = "add" }, Modifier.fillMaxWidth().padding(top = 12.dp).then(motion),
                            enabled = editor.enabled && editor.sheet.sourceVersionId != null) { Text("+   Найти заклинание") }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpellHeader(page: SpellPage, selected: Boolean, held: Request<JsonObject>?, pools: JsonObject, editSlots: () -> Unit) {
    val editor = page.editor
    val derived = page.derived
    val api = page.api
    val action = page.action
    val id = page.id
    var end by remember { mutableStateOf(false) }
    SpellNotice(if (editor.sheet.sourceVersion == "2024")
        "За ход можно потратить только одну ячейку на сотворение заклинаний."
    else "После заклинания бонусным действием в этот же ход можно сотворить только заговор со временем накладывания 1 действие.")
    if (selected && editor.owner && LocalOffline.current) {
        ShareHint("Текущая концентрация доступна после подключения к серверу.")
    } else if (held != null) Loaded(held) { active ->
        if (active.isNotEmpty()) ShareTile(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp), gap = 4.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("КОНЦЕНТРАЦИЯ", Modifier.weight(1f), fontSize = 12.sp,
                    color = Share.colors.muted, fontWeight = FontWeight.Bold)
                ShareIconButton(held::retry, enabled = !held.loading && page.enabled) {
                    Icon(painterResource(Res.drawable.lucide_refresh_cw), "Обновить эффекты концентрации", Modifier.size(18.dp))
                }
                ShareTextButton({ end = true }, enabled = page.enabled) { Text("Прекратить") }
            }
            val spellId = active["spellId"].referenceId()
            val nav = LocalNav.current
            val spell = derived.items[spellId]
            Row(Modifier.fillMaxWidth().clickable(enabled = spellId != null) {
                spellId?.let { nav.go(itemAddress(it, page.sheet.sourceVersionId)) }
            }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!spell?.iconImageUrl.isNullOrBlank()) Artwork(spell.iconImageUrl, spell.name, Modifier.size(36.dp), handbook = true, fit = true)
                else Icon(painterResource(Res.drawable.lucide_wand_sparkles), null, Modifier.size(28.dp), tint = Share.colors.highlight)
                Display(active.text("name").ifBlank { spell?.name.orEmpty() }, 21f)
            }
            if (active["effects"].arrayValue().isNotEmpty()) ShareHint("Связанные эффекты")
            for (raw in active["effects"].arrayValue()) {
                val effect = raw.objectValue()
                ShareValueRow(effect.text("name"),effect["target"].objectValue().text("name"))
            }
            if (end) ShareDialog(onDismissRequest = { end = false },title = { ShareHeading("Прекратить концентрацию?") },
                text = { Text("Связанные эффекты будут сняты.") },
                confirmButton = { ShareButton({
                    end = false
                    page.perform { api.concentrate(id,editor.sheet,end = active.text("id")) }
                }) { Text("Прекратить") } },
                dismissButton = { ShareTextButton({ end = false }) { Text("Отмена") } })
        }
    }
    if (action.busy) ShareSpinner(Modifier.size(24.dp))
    Feedback(action)
    if (remember(derived) { spellCastingBlocked(editor.sheet, derived.items, derived.metadata) })
        SpellNotice("Действующий эффект или доспех препятствует сотворению заклинаний.", warning = true)
    if (editor.canEdit || pools.values.any { it.arrayValue().isNotEmpty() }) {
        SpellPools(page, pools, editSlots)
    }
}

private class SpellDragState {
    val bounds = mutableMapOf<String, Rect>()
    var moving by mutableStateOf<String?>(null)
    var delta by mutableStateOf(Offset.Zero)
    var target by mutableStateOf<String?>(null)
    fun reset() {
        moving = null
        target = null
        delta = Offset.Zero
    }
}

private fun LazyListScope.spellGroups(
    page: SpellPage, entries: List<JsonObject>, tab: JsonObject?, held: JsonObject?,
    columns: Int, availableWidth: Dp, state: SpellDragState, motion: Modifier,
) {
    val byLevel = entries.groupBy { page.derived.items[it.referenceId()]?.data?.get("lvl").number(-1) }
    val entriesInBook = tab?.get("spells").arrayValue()
    val own = entriesInBook.toSet()
    val order = entriesInBook.map { it.objectValue().text("key") }
    val sortable = page.editor.enabled && order.none(String::isBlank) &&
        order.distinct().size == order.size && !tab?.text("key").isNullOrBlank()
    for (level in byLevel.keys.sorted()) {
        val rows = byLevel.getValue(level)
        val count = columns.coerceAtMost(rows.size)
        val draggable = rows.filter { it in own }.map { it.text("key") }
        val enabled = sortable && draggable.size > 1 && draggable.distinct().size == draggable.size
        val lines = rows.chunked(count)
        val prefix = if (tab == null) "gifts" else "tab:"+tab.text("key")
        items(lines.size, key = { "$prefix:$level:$it" }, contentType = { "spell-row" }) { index ->
            val line = lines[index]
            val moving = state.moving
            val raised = moving != null && line.any { it.text("key") == moving }
            Column(Modifier.fillMaxWidth().zIndex(if (raised) 1f else 0f)
                .padding(top = if (index == 0) 12.dp else 8.dp).then(motion),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (index == 0) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(when {
                            level < 0 -> "БЕЗ УРОВНЯ"
                            level == 0 -> "ЗАГОВОРЫ · НЕОГР."
                            else -> "$level КРУГ"
                        }, fontSize = 12.sp,
                            fontWeight = FontWeight.Bold, color = Share.colors.muted)
                        HorizontalDivider(color = Share.colors.outline)
                    }
                }
                state.SpellLine(page, tab, held, line, count, availableWidth, own, order,
                    if (enabled) draggable else emptyList())
            }
        }
    }
}

@Composable
private fun SpellDragState.SpellLine(
    page: SpellPage, tab: JsonObject?, held: JsonObject?, line: List<JsonObject>, count: Int,
    availableWidth: Dp, own: Set<JsonElement>, order: List<String>, draggable: List<String>,
) {
    val editor by rememberUpdatedState(page.editor)
    // Nested formula flows need their real width to choose line breaks. Only
    // raise the minimum height of neighbours, never cap a card at an estimate.
    val density = LocalDensity.current
    var tallest by remember(line, availableWidth, density, page.derived) { mutableIntStateOf(0) }
    val minHeight = with(density) { tallest.toDp() }
    Row(Modifier.fillMaxWidth()
        .onSizeChanged { if (line.size > 1) tallest = it.height },
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (ref in line) key(ref.text("key")) {
            val id = ref.text("key")
            val canMove = id in draggable && ref in own
            if (canMove) DisposableEffect(this@SpellLine,id) {
                onDispose {
                    bounds.remove(id)
                    if (moving == id) reset()
                }
            }
            val drag = if (!canMove) Modifier else
                Modifier.onGloballyPositioned { bounds[id] = it.boundsInRoot() }
                    .pointerInput(this@SpellLine, order, draggable, count, tab?.text("key")) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { moving = id }, onDragCancel = { reset() },
                            onDragEnd = {
                                val destination = target
                                reset()
                                if (destination != null && id != destination && editor.enabled) {
                                    val updated = reorderedKeys(order, id, draggable.indexOf(destination), draggable)
                                    val path = sheetPath("values", "spells", "tabs") +
                                        sheetSelector("key", requireNotNull(tab).getValue("key")) + sheetPath("spells")
                                    editor.edit { listOf(SheetPatch("order", path,
                                        JsonArray(updated.map(::JsonPrimitive)), idField = "key")) }
                                }
                            },
                        ) { change, distance ->
                            change.consume()
                            delta += distance
                            val point = bounds[id]?.center?.plus(delta)
                            target = bounds.entries.firstOrNull { it.key in draggable && point != null && it.value.contains(point) }?.key
                        }
                    }
            Box(Modifier.weight(1f).heightIn(min = minHeight).then(drag).zIndex(if (moving == id) 1f else 0f).graphicsLayer {
                if (moving == id) { translationX = delta.x; translationY = delta.y; alpha = .85f }
            }.then(if (target == id && moving != id) Modifier.border(2.dp, Share.colors.highlight,
                MaterialTheme.shapes.large) else Modifier), propagateMinConstraints = true) {
                SpellRow(page, ref, tab?.takeIf { ref in own }, held)
            }
        }
        repeat(count - line.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
internal fun SpellRow(
    page: SpellPage, ref: JsonObject, tab: JsonObject?, held: JsonObject?,
    compact: Boolean = false, detail: String = "",
) {
    val nav = LocalNav.current
    val id = ref.referenceId() ?: return
    val key = ref.text("key")
    val item = page.derived.items[id]
    val editor = page.editor
    val level = item?.data?.get("lvl").number()
    val prepare = tab?.text("mode") in setOf("prepared","spellbook") && level > 0
    var panel by remember { mutableStateOf("") }
    val score=page.calculations[key]
    val readout = remember(page.derived,key,score) {
        if (score == null || item == null) null else runCatching {
            spellReadout(page.sheet,key,page.derived.items,page.derived.metadata,score)
        }.getOrNull()
    }
    val prepared = prepare && ref["prepared"] == JsonPrimitive(true)
    fun open(metric: String) {
        when {
            readout == null -> nav.go(itemAddress(id, page.sheet.sourceVersionId))
            metric == "attack" -> editor.rolls.promptSpellAttack(readout, prepare && !prepared)
            else -> panel = metric
        }
    }
    if (compact) {
        CombatRow(item?.name ?: "Заклинание №$id", item?.iconImageUrl, Res.drawable.lucide_wand_sparkles,
            detail) { open("show") }
    } else SpellCard(page, item, id, readout, prepared, held, ::open)
    val concentration = if (compact && panel.isNotEmpty() && editor.owner && !LocalOffline.current) {
        rememberRequest(page.id, editor.rolls.applicationUpdate) { page.api.concentration(page.id) }.value
    } else held
    if (readout != null && panel !in listOf("", "replace", "remove")) SpellPanel(page,readout,concentration,
        prepare && !prepared,tab!=null && !compact,{ panel = "remove" },{ panel = "replace" },canPrepare = prepare, metric = panel) { panel = "" }
    if (tab != null && panel == "replace") BookSearch(page,tab,key) { panel = "" }
    if (tab != null && panel == "remove") ShareDialog(onDismissRequest = { panel = "" },
        title = { ShareHeading("Убрать из книги?") },text = { Text(item?.name.orEmpty()) },
        confirmButton = { ShareButton({
            editor.edit { listOf(page.sheet.bookEntry(tab.text("key"),null,page.derived.items,key)) }
            panel = ""
        },destructive = true,enabled = editor.enabled) { Text("Убрать") } },
        dismissButton = { ShareTextButton({ panel = "" }) { Text("Отмена") } })
}
