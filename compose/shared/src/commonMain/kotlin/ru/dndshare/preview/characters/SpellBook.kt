package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
    val id: String,val editor: SheetEditor,val derived: DndDerivedValues,val api: SpellCommands,
    val action: Action,private val reload: (SavedSheet) -> Unit,
) {
    val sheet get() = editor.sheet
    val enabled get() = editor.enabled && !action.busy && !editor.saved.pending
    fun perform(complete: () -> Unit = {}, job: suspend () -> CastReceipt) {
        if (!enabled) return
        action.run {
            editor.rolls.casting = true
            try {
                val receipt = job()
                reload(receipt.sheet)
                editor.rolls.spellResult = receipt.response
                complete()
            } catch (e: IllegalArgumentException) {
                throw Problem(400,e.message ?: "Проверьте параметры заклинания.")
            } finally {
                editor.rolls.casting = api.pending(id)
                editor.rolls.spellUpdate++
            }
        }
    }
}

@Composable
internal fun PendingSpell(id: String,editor: SheetEditor,reload: (SavedSheet) -> Unit) {
    val api = LocalSpace.current.spells
    val state = editor.rolls
    val action = rememberAction()
    val pending = rememberRequest(id,api,state.spellUpdate) { api.pending(id) }
    LaunchedEffect(pending.value) { pending.value?.let { state.casting = it } }
    if (pending.value == true) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp),verticalAlignment = Alignment.CenterVertically) {
            ShareHint("Ожидаем результат применения.",Modifier.weight(1f))
            ShareTextButton({ action.run {
                try {
                    val receipt = api.retry(id)
                    reload(receipt.sheet)
                    state.spellResult = receipt.response
                } finally { state.casting = api.pending(id); state.spellUpdate++ }
            } },enabled = !action.busy) { Text("Получить") }
        }
        Feedback(action)
    }
    state.spellResult?.let { result ->
        fun close() { state.spellResult = null }
        val self = result["self"].objectValue()
        val transfers = result["transfers"].arrayValue().size
        ShareDialog(onDismissRequest = ::close,title = { ShareHeading("Результат применения") },text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if ("concentration" in result) {
                    val name = result["concentration"].objectValue().text("name")
                    Text(if (name.isBlank()) "Концентрация прекращена." else "Концентрация · $name")
                } else if (self.isEmpty() && transfers == 0) Text("Применение отмечено на листе.")
                if (transfers > 0) Text("Передано запросов · $transfers")
                for ((key,name) in listOf("healing" to "Лечение","temporaryHp" to "Временные хиты")) {
                    val roll = self[key].objectValue()
                    if (roll.isNotEmpty()) ShareValueRow(name,roll.text("applied").ifBlank { roll.text("total") })
                }
                for (raw in self["effects"].arrayValue()) Text(raw.objectValue().text("name"))
                for (raw in self["createdItems"].arrayValue()) {
                    val item = raw.objectValue()
                    ShareValueRow(item.text("name"),item.text("count"))
                }
                self.text("note").takeIf { it.isNotBlank() }?.let { ShareHint(it) }
            }
        },confirmButton = { ShareButton(::close) { Text("Готово") } })
    }
}

@Composable
internal fun Spells(id: String,editor: SheetEditor,derived: DndDerivedValues,reload: (SavedSheet) -> Unit) {
    val api = LocalSpace.current.spells
    val action = rememberAction()
    val page = SpellPage(id,editor,derived,api,action,reload)
    val book = editor.sheet.values["spells"].objectValue()
    val tabs = book["tabs"].arrayValue().map { it.objectValue() }
    val grants = book["grants"].arrayValue().map { it.objectValue() }
    val held = rememberRequest(id,editor.owner,editor.rolls.spellUpdate) {
        if (editor.owner) api.concentration(id) else buildJsonObject {}
    }
    var end by remember { mutableStateOf(false) }
    if (editor.sheet.sourceVersion == "2024") ShareTile(Modifier.fillMaxWidth(),color = Share.colors.active) {
        Text("Сотворение заклинаний · 2024",color = Share.colors.info)
        ShareHint("За ход можно потратить только одну ячейку на сотворение заклинаний.")
    }
    if (editor.owner) Loaded(held) { active ->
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
    if (book.isEmpty()) ShareHint("У персонажа нет книги заклинаний.")
    for ((pool, entries) in book["slot_pools"].objectValue()) {
        val rows = entries.arrayValue().filterIsInstance<JsonObject>()
        if (rows.isEmpty()) continue
        ShareHint(if (pool == "short_rest") "Ячейки короткого отдыха" else "Ячейки длительного отдыха")
        for (row in rows) {
            val level = row["level"].number()
            val total = row["total"].number().coerceAtLeast(0)
            val left = (total-row["used"].number()).coerceIn(0,total)
            val label = "Круг $level · из $total"
            if (editor.enabled && pool in setOf("short_rest","long_rest")) Counter(label,left,0..total) {
                editor.edit { listOf(spellSlotUsedPatch(editor.sheet,pool,level,total-it)) }
            } else ShareValueRow(label,left.toString())
        }
    }
    val assigned = tabs.map { it.text("key") }.toSet()
    for (tab in tabs) key(tab.text("key")) {
        val key = tab.text("key")
        val own = tab["spells"].arrayValue().map { it.objectValue() }
        val extra = grants.filter { it.text("tab_key") == key }
        val rules = spellBookRules(editor.sheet,tab,derived.items)
        var panel by remember { mutableStateOf("") }
        ShareHeading(tab.label().ifBlank { "Книга заклинаний" })
        rules?.preparedLimit?.let { limit -> ShareHint("Подготовлено · " + preparedSpellCount(own,derived.items) + " / $limit") }
        if (editor.owner && key.isNotBlank()) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ShareSecondaryButton({ panel = "add" },enabled = editor.enabled && editor.sheet.sourceVersionId != null) {
                Text("+ Заклинание")
            }
            ShareTextButton({ panel = "adjust" },enabled = editor.enabled) { Text("Бонусы") }
        }
        if (panel == "add") BookSearch(page,tab) { panel = "" }
        if (panel == "adjust") BookSettings(page,tab) { panel = "" }
        for (ref in own + extra) key(ref.text("key")) {
            SpellRow(page,ref,tab.takeIf { ref in own },held.value)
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
    val readout = remember(page.derived,key) {
        if (key.isEmpty() || item == null) null else runCatching {
            spellReadout(page.sheet,key,page.derived.items,page.derived.metadata)
        }.getOrNull()
    }
    ShareTile(Modifier.fillMaxWidth(),onClick = {
        if (readout != null) panel = "show" else nav.go("/handbook/item/$id")
    },padding = PaddingValues(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Artwork(item?.iconImageUrl,item?.name.orEmpty(),Modifier.size(42.dp))
            Column(Modifier.weight(1f)) {
                Text(item?.name ?: "Заклинание №$id",fontWeight = FontWeight.SemiBold)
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
            if (damage["range_attack"] == JsonPrimitive(true)) ShareHint("Атака · " + signed(readout.attack))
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
