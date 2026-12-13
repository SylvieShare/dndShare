package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.Res
import ru.sylvieshare.ui.*

private val redTabs = listOf("База", "Навыки", "Бой", "Киберимпланты", "Сеть", "Предметы", "Роли и развитие", "Личность", "Дневник")

@Composable
internal fun RedSheet(id: String, editor: SheetEditor, preview: Boolean, reload: (SavedSheet) -> Unit) {
    val space = LocalSpace.current
    val values = editor.sheet.values
    val stats = values["stats"].objectValue()
    val action = rememberAction()
    val rules = rememberRequest(Unit) {
        RedCore(WireJson.parseToJsonElement(Res.readBytes("files/red.json").decodeToString()).jsonObject)
    }
    val catalogue = rememberRequest(space, cache = { space.catalogue.cachedRed() }) { space.catalogue.red() }
    val items = remember(catalogue.value) { catalogue.value.orEmpty().associateBy { it.redKey } }
    val pending = rememberRequest(space, id) { if (editor.owner) space.redRolls.pending(id) ?: buildJsonObject {} else buildJsonObject {} }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var command by remember { mutableStateOf<JsonObject?>(null) }
    var result by remember { mutableStateOf<JsonObject?>(null) }
    val unconfirmed = pending.value?.takeIf { it.isNotEmpty() }
    val tabs = if (preview) redTabs.dropLast(1) else redTabs
    fun roll(payload: JsonObject?) {
        action.run {
            try {
                val (rolled, updated) = space.redRolls.perform(id, payload)
                reload(updated)
                result = rolled
                command = null
            } catch (failure: Exception) {
                failure.explanation()
                if (failure is Problem && failure.status == 409) space.characters.cached(id)?.let(reload)
                command = null
                throw failure
            } finally { pending.retry() }
        }
    }
    ScrollTabs(tabs, tab) { tab = it }
    Feedback(action)
    if (unconfirmed != null) ShareTextButton({ roll(null) }, enabled = !action.busy) {
        Text("Получить предыдущий бросок · " + unconfirmed.text("title"))
    }
    val allowed = editor.enabled && !editor.saved.pending && !action.busy && !pending.loading &&
        unconfirmed == null && pending.failure == null
    Loaded(rules) { core ->
        key(tab) {
            Page {
                val inventory = values["inventory"].objectValue()["entries"].arrayValue().filterIsInstance<JsonObject>()
                when (tab) {
                    0 -> {
                        EditableText(editor, "Псевдоним", listOf("identity","handle"))
                        if (editor.owner) PortraitField(values["identity"].objectValue()["avatar"] as? JsonObject,
                            false, editor.enabled) { editor.set(listOf("identity","avatar"), it ?: JsonNull) }
                        else Artwork(editor.sheet.portrait, editor.sheet.name, Modifier.fillMaxWidth().height(166.dp))
                        RedVitals(editor)
                        ShareHeading("Характеристики")
                        for (stat in core.stats) {
                            val code = stat.text("key")
                            val value = stats[code].number()
                            if (editor.enabled) Counter(stat.text("name"), value, 0..100) {
                                editor.set(listOf("stats", code), JsonPrimitive(it))
                            } else ShareValueRow(stat.text("name"), value.toString())
                        }
                    }
                    1 -> {
                        var query by rememberSaveable { mutableStateOf("") }
                        SearchField(query, "Найти навык") { query = it }
                        val known = values["skills"].arrayValue().filterIsInstance<JsonObject>()
                        for (skill in core.skills) {
                            val key = skill.text("key")
                            val base = stats[skill.text("statKey")].number()
                            val ranks = known.filter { it.text("key") == key }.ifEmpty { listOf(JsonObject(emptyMap())) }
                            for (row in ranks) {
                                val name = listOf(skill.text("name"), row.text("specialization")).filter(String::isNotBlank).joinToString(" · ")
                                if (!name.contains(query, true)) continue
                                val rank = row["rank"].number()
                                ShareValueRow(name, "$base + $rank", filled = true, onClick = if (!allowed) null else ({
                                    command = buildJsonObject {
                                        put("kind", "check"); put("title", name); put("skillKey", key)
                                        if (row.text("uid").isNotEmpty()) put("skillUid", row.text("uid"))
                                    }
                                }))
                            }
                        }
                    }
                    2 -> {
                        RedVitals(editor)
                        for ((kind, name) in listOf("initiative" to "Инициатива", "death" to "Спасбросок от смерти")) {
                            ShareSecondaryButton({ command = buildJsonObject { put("kind",kind); put("title",name) } },
                                enabled = allowed) { Text(name) }
                        }
                        RedEquipment(inventory.filter { it["equipped"] == JsonPrimitive(true) }, items)
                    }
                    3 -> {
                        val implants = values["cyberware"].objectValue()["installations"].arrayValue().filterIsInstance<JsonObject>()
                        SectionHeading("Киберимпланты", implants.size)
                        for (row in implants) {
                            val record = items[row.text("key")]
                            ShareTile(Modifier.fillMaxWidth()) {
                                Text(record?.name ?: row.text("key"))
                                ShareHint(row.text("location").ifEmpty { "Установлен" })
                                if (row["disabled"] == JsonPrimitive(true)) ShareHint("Отключён")
                                record?.data?.text("description")?.let { RichDescription(it) }
                            }
                        }
                    }
                    4 -> {
                        val net = values["netrunning"].objectValue()
                        val deck = inventory.find { it.text("uid") == net.text("deckUid") }
                        ShareHeading(deck?.let { items[it.text("key")]?.name } ?: "Кибердека не выбрана")
                        for (program in net["loadedPrograms"].arrayValue().filterIsInstance<JsonObject>()) {
                            val active = program["active"] == JsonPrimitive(true)
                            ShareValueRow(items[program.text("key")]?.name ?: program.text("key"),
                                if (active) "Активна" else "Загружена", filled = true)
                        }
                    }
                    5 -> {
                        val cash = values["economy"].objectValue().text("cashEb")
                        ShareValueRow("На счету", "$cash €$", filled = true)
                        Loaded(catalogue) { RedEquipment(inventory, items) }
                    }
                    6 -> {
                        for (row in values["roles"].arrayValue().filterIsInstance<JsonObject>()) {
                            val role = core.roles.firstOrNull { it.text("key") == row.text("key") }
                            ShareValueRow(role?.text("name") ?: row.text("key"), "Ранг " + row.text("rank"), filled = true)
                            role?.let { ShareHint(it.text("description")) }
                        }
                        for ((key, name) in listOf("ipAvailable" to "Очки развития", "ipSpent" to "Потрачено", "reputation" to "Репутация")) {
                            ShareValueRow(name, values["progression"].objectValue()[key].number().toString())
                        }
                    }
                    7 -> {
                        val role = values["roles"].arrayValue().firstOrNull().objectValue().text("key")
                        val specific = core.roles.firstOrNull { it.text("key") == role }
                        for ((key, fields) in listOf("general" to core.data["lifepath"], "roleSpecific" to specific?.get("life"))) {
                            for (row in fields.arrayValue().filterIsInstance<JsonArray>()) {
                                EditableText(editor, row[1].jsonPrimitive.content, listOf("lifepath",key,row.first().jsonPrimitive.content))
                            }
                        }
                        EditableText(editor, "Заметки", listOf("lifepath","notes"), true)
                    }
                    8 -> if (!preview) JournalPage(id, space.journal, editor.owner)
                }
            }
        }
    }
    command?.let { request ->
        var luck by remember { mutableIntStateOf(0) }
        var modifier by remember { mutableIntStateOf(0) }
        var difficulty by remember { mutableStateOf("") }
        ShareDialog(onDismissRequest = { if (!action.busy) command = null },
            title = { ShareHeading(request.text("title")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Counter("Модификатор", modifier, -99..99) { modifier = it }
                    if (request.text("kind") != "death") Counter("Потратить удачу", luck, 0..values["luck"].objectValue()["current"].number().coerceAtLeast(0)) { luck = it }
                    if (request.text("kind") == "check") ShareLabeledField(difficulty, {
                        difficulty = it.filter(Char::isDigit).take(3)
                    }, "Сложность", hint = "необязательно")
                }
            },
            confirmButton = { ShareButton({
                roll(buildJsonObject {
                    request.forEach { (key,value) -> put(key,value) }
                    put("luck", luck); put("modifier", modifier)
                    difficulty.toIntOrNull()?.let { put("dv", it) }
                })
            }, enabled = allowed, busy = action.busy) { Text("Бросить") } },
            dismissButton = { ShareTextButton({ command = null }, enabled = !action.busy) { Text("Отмена") } })
    }
    result?.let { r ->
        ShareDialog(onDismissRequest = { result = null }, title = { ShareHeading(r.text("title")) },
            text = {
                Column {
                    Display(r.text("total"), 42f)
                    ShareHint("Кубики · " + r["dice"].arrayValue().joinToString(" · ") { it.jsonPrimitive.content })
                    if (r["success"] is JsonPrimitive) Text(if (r["success"] == JsonPrimitive(true)) "Успех" else "Провал")
                }
            }, confirmButton = { ShareButton({ result = null }) { Text("Готово") } })
    }
}

@Composable
private fun RedVitals(editor: SheetEditor) {
    val values = editor.sheet.values
    for ((key,label) in listOf("health" to "Здоровье", "luck" to "Удача", "humanity" to "Человечность")) {
        val n = values[key].objectValue()["current"].number()
        if (editor.enabled) Counter(label, n, when(key) { "luck" -> 0..values["stats"].objectValue()["LUCK"].number().coerceAtLeast(0); "humanity" -> -1000..1000; else -> 0..1000 }) { editor.set(listOf(key,"current"),JsonPrimitive(it)) }
        else ShareValueRow(label,n.toString())
    }
}

@Composable
private fun RedEquipment(rows: List<JsonObject>, items: Map<String,CatalogueItem>) {
    if (rows.isEmpty()) ShareHint("Нет предметов.")
    for (row in rows) {
        val record = items[row.text("key")]
        ShareTile(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (record?.iconImageUrl != null) Artwork(record.iconImageUrl, record.name)
                Text(record?.name ?: row.text("key"), Modifier.weight(1f), fontWeight = FontWeight.Bold)
                ShareHint("× " + row["count"].number(1))
            }
            if (row["equipped"] == JsonPrimitive(true)) ShareHint("Экипировано")
        }
    }
}
