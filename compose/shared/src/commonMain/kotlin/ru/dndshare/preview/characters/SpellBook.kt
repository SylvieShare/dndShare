package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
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
internal fun Spells(id: String,editor: SheetEditor,derived: DndDerivedValues,inSession:Boolean) {
    val api = LocalSpace.current.applications
    val action = rememberAction()
    val scores=if (derived.missingEffects) emptyMap() else requireNotNull(derived.calculated).spells
    val page=SpellPage(id,editor,derived,api,action,inSession,scores)
    val book = editor.sheet.values["spells"].objectValue()
    val tabs = book["tabs"].arrayValue().map { it.objectValue() }
    val grants = book["grants"].arrayValue().map { it.objectValue() }
    val held = rememberRequest(id,editor.owner,editor.rolls.applicationUpdate) {
        if (editor.owner) api.concentration(id) else buildJsonObject {}
    }
    var end by remember { mutableStateOf(false) }
    if (editor.sheet.sourceVersion == "2024") ShareTile(Modifier.fillMaxWidth(),color = Share.colors.active) {
        Text("Сотворение заклинаний · 2024",color = Share.colors.info)
        ShareHint("За ход можно потратить только одну ячейку на сотворение заклинаний.")
    }
    if (editor.owner && LocalOffline.current && held.value==null) {
        ShareHint("Текущая концентрация доступна после подключения к серверу.")
    } else if (editor.owner) Loaded(held) { active ->
        if (active.isNotEmpty()) ShareTile(Modifier.fillMaxWidth(),selected = true) {
            ShareHint("Концентрация")
            Text(active.text("name"),style = MaterialTheme.typography.titleMedium)
            for (raw in active["effects"].arrayValue()) {
                val effect = raw.objectValue()
                ShareValueRow(effect.text("name"),effect["target"].objectValue().text("name"))
            }
            ShareTextButton({ end = true },enabled = page.enabled) { Text("Прекратить") }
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
    if (editor.sheet.sourceVersion == "2014") {
        ShareTile(Modifier.fillMaxWidth(), color = Share.colors.active, padding = PaddingValues(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(painterResource(Res.drawable.lucide_book_open), null, Modifier.size(24.dp), tint = Share.colors.info)
                ShareHint("После заклинания бонусным действием в этот же ход можно сотворить только заговор со временем сотворения 1 действие.")
            }
        }
    }
    if (book.isEmpty()) ShareHint("У персонажа нет книги заклинаний.")
    val pools = book["slot_pools"].objectValue()
    var editSlots by remember { mutableStateOf(false) }
    var addTab by remember { mutableStateOf(false) }
    if (editSlots) PoolEditor(page) { editSlots = false }
    if (addTab) BookEditor(page, null) { addTab = false }
    if (editor.owner || pools.isNotEmpty()) {
        ShareTile(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Kicker("Ячейки заклинаний", 11)
                if (editor.owner) ShareIconButton({ editSlots = true }, enabled = editor.enabled) {
                    Icon(painterResource(Res.drawable.lucide_pencil), "Изменить ячейки", Modifier.size(16.dp))
                }
            }
            for ((pool, entries) in pools) {
                val rows = entries.arrayValue().filterIsInstance<JsonObject>()
                if (rows.isEmpty()) continue
                if (pools.size > 1 || pool == "short_rest")
                    ShareHint(if (pool == "short_rest") "Короткий отдых" else "Длительный отдых")
                for (row in rows) {
                    val level = row["level"].number()
                    val total = row["total"].number().coerceAtLeast(0)
                    val left = (total - row["used"].number()).coerceIn(0, total)
                    val editable = editor.enabled && pool in setOf("short_rest","long_rest")
                    fun change(next: Int) {
                        editor.edit { listOf(spellSlotUsedPatch(editor.sheet, pool, level, total - next)) }
                    }
                    if (total in 1..30) Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.width(46.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(level.toString(), fontWeight = FontWeight.Bold)
                            ShareHint("круг")
                        }
                        FlowRow(Modifier.weight(1f)) {
                            for (position in 1..total) {
                                ChargeOrb("Круг $level", Share.colors.accent, position <= left,
                                    if (position == left) position - 1 else position, total, editable, ::change)
                            }
                        }
                    } else if (editable) Counter("Круг $level", left, 0..total, ::change)
                    else ShareValueRow("Круг $level", "$left / $total")
                }
            }
        }
    }
    val assigned = tabs.map { it.text("key") }.toSet()
    var selected by rememberSaveable(id) { mutableStateOf("") }
    val active = tabs.indexOfFirst { it.text("key") == selected }.coerceAtLeast(0)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (tabs.isNotEmpty()) Box(Modifier.weight(1f)) {
            ScrollTabs(tabs.map { it.label().ifBlank { "Книга заклинаний" } }, active) {
                selected = tabs[it].text("key")
            }
        }
        if (editor.owner) ShareIconButton({ addTab = true }, enabled = editor.enabled) {
            Icon(painterResource(Res.drawable.lucide_plus), "Добавить вкладку")
        }
    }
    val bookMotion = Modifier.sharePageTransition(tabs.getOrNull(active)?.text("key"), active)
    Column(Modifier.fillMaxWidth().then(bookMotion), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        tabs.getOrNull(active)?.let { tab ->
            key(tab.text("key")) {
                val key = tab.text("key")
                val own = tab["spells"].arrayValue().map { it.objectValue() }
                val extra = grants.filter { it.text("tab_key") == key }
                val rules = spellBookRules(editor.sheet,tab,derived.items)
                var panel by remember { mutableStateOf("") }
                CasterSummary(page, tab) { panel = "adjust" }
                rules?.preparedLimit?.let { limit -> ShareHint("Подготовлено · " + preparedSpellCount(own,derived.items) + " / $limit") }
                if (panel == "add") BookSearch(page,tab) { panel = "" }
                if (panel == "adjust") BookEditor(page,tab) { panel = "" }
                val byLevel = (own + extra).groupBy { derived.items[it.referenceId()]?.data?.get("lvl").number() }
                for (level in byLevel.keys.sorted()) {
                    val rows = byLevel.getValue(level)
                    SectionHeading(if (level == 0) "БЕЗ УРОВНЯ" else "$level КРУГ", rows.size)
                    for (ref in rows) key(ref.text("key")) {
                        SpellRow(page,ref,tab.takeIf { ref in own },held.value)
                    }
                }
                if (editor.owner && key.isNotBlank()) ShareSecondaryButton({ panel = "add" }, Modifier.fillMaxWidth(),
                    enabled = editor.enabled && editor.sheet.sourceVersionId != null) { Text("+   Найти заклинание") }
            }
        }
    }
    val other = grants.filterNot { it.text("tab_key") in assigned }
    if (other.isNotEmpty()) {
        ShareHeading("Врождённая магия и дары")
        for (ref in other) key(ref.text("key")) { SpellRow(page,ref,null,held.value) }
    }
}

@Composable
private fun SpellRow(page: SpellPage,ref: JsonObject,tab: JsonObject?,held: JsonObject?) {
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
    ShareTile(Modifier.fillMaxWidth(),onClick = {
        if (readout != null) panel = "show" else nav.go(itemAddress(id,page.sheet.sourceVersionId))
    },padding = PaddingValues(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Artwork(item?.iconImageUrl,item?.name.orEmpty(),Modifier.size(42.dp))
            Column(Modifier.weight(1f)) {
                Display(item?.name ?: "Заклинание №$id", 20f)
                item?.nameEn?.takeIf { it.isNotBlank() }?.let { ShareHint(it) }
                if (item != null) ShareHint(listOfNotNull(if (level == 0) "Заговор" else "$level круг",
                    if (item.data["concentration"] == JsonPrimitive(true)) "Концентрация" else null,
                    if (item.data["ritual"] == JsonPrimitive(true)) "Ритуал" else null).joinToString(" · "))
            }
            if (prepare && key.isNotBlank()) ShareSwitch(ref["prepared"] == JsonPrimitive(true),{ value ->
                editor.edit { listOf(spellPreparationPatch(page.sheet,key,value,page.derived.items)) }
            },enabled = editor.enabled)
        }
        if (readout != null) {
            val damage = item?.data?.get("damage").objectValue()
            if (damage["range_attack"] == JsonPrimitive(true)) {
                ShareValueRow("Атака", signed(readout.attack), filled = true, onClick = { panel = "show" })
            }
            if (damage.text("save_ability").isNotBlank()) ShareHint("Сложность · " + readout.save)
        }
    }
    if (readout != null && panel == "show") SpellPanel(page,readout,held,
        prepare && ref["prepared"] != JsonPrimitive(true),tab!=null,{ panel = "remove" },{ panel = "replace" }) { panel = "" }
    if (tab != null && panel == "replace") BookSearch(page,tab,key) { panel = "" }
    if (tab != null && panel == "remove") ShareDialog(onDismissRequest = { panel = "" },
        title = { ShareHeading("Убрать из книги?") },text = { Text(item?.name.orEmpty()) },
        confirmButton = { ShareButton({
            editor.edit { listOf(page.sheet.bookEntry(tab.text("key"),null,page.derived.items,key)) }
            panel = ""
        },destructive = true,enabled = editor.enabled) { Text("Убрать") } },
        dismissButton = { ShareTextButton({ panel = "" }) { Text("Отмена") } })
}
