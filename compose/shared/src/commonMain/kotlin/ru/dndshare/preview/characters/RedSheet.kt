package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

private val redTabs = listOf("База", "Навыки", "Бой", "Киберимпланты", "Сеть", "Предметы", "Роли и развитие", "Личность", "Дневник")

@Composable
internal fun RedSheet(id: String, editor: SheetEditor, preview: Boolean, reload: (SavedSheet) -> Unit) {
    val space = LocalSpace.current
    val values = editor.sheet.values
    val action = rememberAction()
    val rules = rememberRequest(Unit) {
        redCore()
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
    SystemSections(tabs,listOf(Res.drawable.sheet_tab_personality,Res.drawable.sheet_tab_stats,
        Res.drawable.sheet_tab_weapons,Res.drawable.sheet_tab_red_cyberware,Res.drawable.sheet_tab_red_net,
        Res.drawable.sheet_container_box,Res.drawable.sheet_tab_red_roles,Res.drawable.sheet_tab_personality,
        Res.drawable.sheet_edit_note),tab) { tab=it }
    Feedback(action)
    if (unconfirmed != null) ShareTextButton({ roll(null) }, enabled = !action.busy) {
        Text("Получить предыдущий бросок · " + unconfirmed.text("title"))
    }
    val allowed = editor.enabled && !editor.saved.pending && !action.busy && !pending.loading &&
        unconfirmed == null && pending.failure == null
    Loaded(rules) { core ->
        key(tab) {
            Page {
                val actor = remember(values,core,items) { RedPlay(values,core,items) }
                val modifiers = remember(actor) { RedModifiers(actor) }
                when (tab) {
                    0 -> RedDashboard(editor,actor,modifiers,allowed,preview) { command=it }
                    1 -> {
                        var query by rememberSaveable { mutableStateOf("") }
                        SearchField(query, "Найти навык") { query = it }
                        val known = values["skills"].arrayValue().filterIsInstance<JsonObject>()
                        for (skill in core.skills) {
                            val key = skill.text("key")
                            val base = modifiers.score(skill.text("statKey"))
                            val ranks = known.filter { it.text("key") == key }.ifEmpty { listOf(JsonObject(emptyMap())) }
                            for (row in ranks) {
                                val name = listOf(skill.text("name"), row.text("specialization")).filter(String::isNotBlank).joinToString(" · ")
                                if (!name.contains(query, true)) continue
                                val rank = row["rank"].number()
                                key(key,row.text("uid")) {
                                    var editing by remember { mutableStateOf(false) }
                                    Row(verticalAlignment=Alignment.CenterVertically) {
                                        Box(Modifier.weight(1f)) {
                                            ShareValueRow(name, "$base + $rank", filled = true, onClick = if (!allowed) null else ({
                                                command = buildJsonObject {
                                                    put("kind", "check"); put("title", name); put("skillKey", key)
                                                    put("statKey",skill.text("statKey"))
                                                    if (row.text("uid").isNotEmpty()) put("skillUid", row.text("uid"))
                                                }
                                            }))
                                        }
                                        if (editor.owner) ShareIconButton({ editing=true },enabled=editor.enabled) {
                                            Icon(painterResource(Res.drawable.lucide_pencil),"Изменить навык "+name,Modifier.size(18.dp))
                                        }
                                    }
                                    if (editing) RedSkillEditor(actor,editor,skill,row.takeIf { it.isNotEmpty() }) { editing=false }
                                }
                            }
                        }
                    }
                    2 -> {
                        val hp = RedHealth(actor,modifiers)
                        RedCondition(editor,hp,allowed) { command=it }
                        RedProtection(editor,hp,preview)
                        RedGear(actor,editor,combat=true)
                    }
                    3 -> Loaded(catalogue) { RedAugments(actor,editor) }
                    4 -> Loaded(catalogue) { RedNetwork(actor,editor,allowed) { command=it } }
                    5 -> Loaded(catalogue) { RedGear(actor,editor) }
                    6 -> RedProgress(actor,editor)
                    7 -> {
                        EditableText(editor,"Псевдоним",listOf("identity","handle"))
                        if (editor.owner) PortraitField(values["identity"].objectValue()["avatar"] as? JsonObject,
                            false,editor.enabled) { editor.set(listOf("identity","avatar"),it ?: JsonNull) }
                        else Artwork(editor.sheet.portrait,editor.sheet.name,Modifier.fillMaxWidth().height(166.dp))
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
        val manualDifficulty=request.text("kind")=="interface" &&
            request.text("mode") in setOf("zap","program") && request.text("targetNodeUid").isBlank()
        var difficulty by remember { mutableStateOf("") }
        val threat=request.text("kind")=="net-threat"
        val valid=(difficulty.isEmpty() && !manualDifficulty) || (difficulty.toIntOrNull() ?: -1) in 0..200
        ShareDialog(onDismissRequest = { if (!action.busy) command = null },
            title = { ShareHeading(request.text("title")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (threat) ShareHint("Это ход игрового противника. Персонаж не тратит удачу.")
                    else Counter("Модификатор", modifier, -99..99) { modifier = it }
                    if (!threat && request.text("kind") != "death") Counter("Потратить удачу", luck, 0..values["luck"].objectValue()["current"].number().coerceIn(0,20)) { luck = it }
                    if (request["dv"]!=null) ShareValueRow("Сложность",request.text("dv"))
                    if (request.text("kind") == "check" || manualDifficulty) ShareLabeledField(difficulty, {
                        difficulty = it.filter(Char::isDigit).take(3)
                    }, "Сложность", hint = if (manualDifficulty) "Результат защиты цели" else "необязательно")
                    if (difficulty.isNotBlank() && !valid) ShareHint("Сложность должна быть от 0 до 200.")
                }
            },
            confirmButton = { ShareButton({
                roll(buildJsonObject {
                    request.forEach { (key,value) -> put(key,value) }
                    put("luck", luck); put("modifier", modifier)
                    difficulty.toIntOrNull()?.let { put("dv", it) }
                })
            }, enabled = allowed && valid, busy = action.busy) { Text("Бросить") } },
            dismissButton = { ShareTextButton({ command = null }, enabled = !action.busy) { Text("Отмена") } })
    }
    result?.let { r ->
        ShareDialog(onDismissRequest = { result = null }, title = { ShareHeading(r.text("title")) },
            text = {
                Column {
                    Display(r.text("total"), 42f)
                    ShareHint("Кубики · " + r["dice"].arrayValue().joinToString(" · ") { it.jsonPrimitive.content })
                    if (r["opponentTotal"].number()!=0 || r["opponentDice"].arrayValue().isNotEmpty())
                        ShareValueRow("Противник",r.text("opponentTotal"))
                    if (r["dv"].number()>0) ShareValueRow("Сложность",r.text("dv"))
                    if (r["damage"].number()>0) ShareValueRow("Урон",r.text("damage"))
                    r.text("effect").takeIf { it.isNotBlank() }?.let { Text(it) }
                    if (r["success"] is JsonPrimitive) Text(if (r["success"] == JsonPrimitive(true)) "Успех" else "Провал")
                }
            }, confirmButton = { ShareButton({ result = null }) { Text("Готово") } })
    }
}
