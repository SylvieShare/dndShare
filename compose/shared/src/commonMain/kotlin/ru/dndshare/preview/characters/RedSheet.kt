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

private val redTabs = listOf("Сводка", "Навыки", "Бой", "Киберимпланты", "Сеть", "Предметы", "Роли и развитие", "Личность", "Дневник")

@Composable
internal fun RedSheet(id: String, editor: SheetEditor, preview: Boolean, master: MasterSheet?, reload: (SavedSheet) -> Unit) {
    val space = LocalSpace.current
    val values = editor.sheet.values
    val action = rememberAction()
    val rules = rememberRequest(Unit) {
        redCore()
    }
    val catalogue = rememberRequest(space, cache = { space.catalogue.cachedRed() }) { space.catalogue.red() }
    val items = remember(catalogue.value) { catalogue.value.orEmpty().associateBy { it.redKey } }
    val pending = rememberRequest(space, id, master) {
        when {
            master != null -> master.pendingRedRoll()
            editor.owner -> space.redRolls.pending(id)
            else -> null
        } ?: buildJsonObject {}
    }
    val nav=LocalNav.current
    val linked=linkArgument(nav.current,"tab")
    var tab by rememberSaveable(id,linked) {
        mutableIntStateOf(redSheetIds.indexOf(linked).takeIf { it>=0 && (!preview || it<redTabs.lastIndex) } ?: 0)
    }
    fun select(index:Int) {
        tab=index
        if (!preview) nav.sheetSection(id,redSheetIds[index].takeIf { index!=0 })
    }
    var command by remember { mutableStateOf<JsonObject?>(null) }
    var result by remember { mutableStateOf<JsonObject?>(null) }
    val unconfirmed = pending.value?.takeIf { it.isNotEmpty() }
    val tabs = if (preview) redTabs.dropLast(1) else redTabs
    fun roll(payload: JsonObject?) {
        action.run {
            try {
                val (rolled, updated) = when {
                    master != null -> master.performRedRoll(payload)
                    editor.owner -> {
                        val room=editor.eventSession
                        val input=if (payload==null || room==null) payload else JsonObject(payload+("sessionUuid" to JsonPrimitive(room)))
                        space.redRolls.perform(id,input,editor.saved.sheet)
                    }
                    else -> throw Problem(403, "Бросок недоступен.")
                }
                reload(updated)
                result = rolled
                command = null
            } catch (failure: Exception) {
                failure.explanation()
                if (failure is Problem && failure.status == 409) (master?.characters ?: space.characters).cached(id)?.let(reload)
                command = null
                throw failure
            } finally { pending.retry() }
        }
    }
    val tabMotion = remember { ShareTabMotion() }
    RedNavigation(tabs,tab,tabMotion) { select(it) }
    if (action.error != null || unconfirmed != null) Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Feedback(action)
        if (unconfirmed != null) ShareTextButton({ roll(null) }, enabled = !action.busy) {
            Text("Получить предыдущий бросок · " + unconfirmed.text("title"))
        }
    }
    val allowed = editor.enabled && !editor.saved.pending && !action.busy && !pending.loading &&
        unconfirmed == null && pending.failure == null
    val dictionary=redDictionary(editor.sheet)
    Loaded(rules) { core ->
        val actor=remember(values,core,items) { RedPlay(values,core,items) }
        val engine=LocalSheetEngine.current
        val projection=rememberRequest(actor,engine) { actor.modifiers(engine) }
        var previous by remember(id,engine) { mutableStateOf<Pair<RedPlay,RedModifiers>?>(null) }
        if (calculationFailed(projection)) return@Loaded
        val snapshot=projection.value?.let { actor to it } ?: previous
        if (snapshot==null) {
            Loaded(projection) {}
            return@Loaded
        }
        SideEffect { previous=snapshot }
        val (visible,stats)=snapshot
        val current=if (projection.value==null || unconfirmed!=null || action.busy) editor.pauseEdits() else editor
        val hp=remember(visible,stats) { RedHealth(visible,stats) }
        val ready=allowed && projection.value!=null && catalogue.value!=null
        CompositionLocalProvider(LocalRedDictionary provides dictionary) {
        command?.takeIf { it.text("kind") in setOf("attack","damage") }?.let { request ->
            RedWeaponRollDialog(hp,request,ready,action.busy,{command=null},::roll)
        }
        ShareTabPager(tabs.indices.toList(), tab, { select(it) }, swipeEnabled = LocalWindow.current != ShareWindow.Desktop, tabMotion = tabMotion) { page ->
            if (page == 8) {
                if (!preview && tab == 8) JournalPage(editor,space.journal)
            } else Page(horizontal = if (LocalWindow.current == ShareWindow.Phone) 12.dp else 16.dp) {
                if (catalogue.failure!=null && page in listOf(0,1,2)) {
                    ShareTextButton(catalogue::retry) { Text("Обновить справочник RED") }
                }
                when (page) {
                    0 -> RedDashboard(current,hp,ready,preview,::select) {command=it}
                    1 -> RedSkills(visible,current,stats,ready && !hp.dead,{command=it})
                    2 -> {
                        RedCondition(current,hp)
                        RedProtection(current,hp,preview)
                        RedGear(visible,current,hp,ready,combat=true) { command=it }
                        RedActions(current,hp,ready) {command=it}
                        RedEffects(current,hp,ready) {command=it}
                    }
                    3 -> Loaded(catalogue) { RedAugments(visible,current,stats) }
                    4 -> Loaded(catalogue) { RedNetwork(visible,current,ready) { command=it } }
                    5 -> Loaded(catalogue) { RedGear(visible,current,hp,ready) { command=it } }
                    6 -> RedProgress(visible,current,ready && !hp.dead) {command=it}
                    7 -> {
                        EditableText(editor,"Псевдоним",listOf("identity","handle"))
                        if (editor.owner) PortraitField(values["identity"].objectValue()["avatar"] as? JsonObject,
                            false,editor.enabled) { editor.set(listOf("identity","avatar"),it ?: JsonNull) }
                        else editor.sheet.portrait?.let { portrait ->
                            Artwork(portrait,editor.sheet.name,Modifier.fillMaxWidth().height(166.dp))
                        }
                        val role = values["roles"].arrayValue().firstOrNull().objectValue().text("key")
                        val specific = core.roles.firstOrNull { it.text("key") == role }
                        for ((key, fields) in listOf("general" to core.data["lifepath"], "roleSpecific" to specific?.get("life"))) {
                            for (row in fields.arrayValue().filterIsInstance<JsonArray>()) {
                                EditableText(editor, row[1].jsonPrimitive.content, listOf("lifepath",key,row.first().jsonPrimitive.content))
                            }
                        }
                        EditableText(editor, "Заметки", listOf("lifepath","notes"), true)
                    }
                }
            }
        }
        }
    }
    command?.takeUnless { it.text("kind") in setOf("attack","damage") }?.let { request ->
        var luck by remember { mutableIntStateOf(0) }
        var modifier by remember { mutableIntStateOf(0) }
        val manualDifficulty=request.text("kind")=="interface" &&
            request.text("mode") in setOf("zap","program") && request.text("targetNodeUid").isBlank()
        var difficulty by remember { mutableStateOf("") }
        val threat=request.text("kind")=="net-threat"
        val backup=request.text("roleKey")=="lawman"
        val publication=request.text("roleKey")=="media" && request.text("mode")=="publication"
        val valid=luck<=values["luck"].objectValue()["current"].number().coerceIn(0,20) && ((difficulty.isEmpty() && !manualDifficulty) || (difficulty.toIntOrNull() ?: -1) in 0..200)
        ShareDialog(onDismissRequest = { if (!action.busy) command = null },
            title = { ShareHeading(request.text("title")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (threat) ShareHint("Это ход игрового противника. Персонаж не тратит удачу.")
                    else if (backup) ShareHint("Подкрепление · d10 без модификаторов и удачи.")
                    else if (publication) Counter("Доказательства",modifier,0..3) {modifier=it}
                    else if (request.text("kind")!="death") Counter("Модификатор", modifier, -100..100) { modifier = it }
                    if (request.text("kind")=="manufacture-medicine")
                        ShareHint("Изготовление займёт час. Материалы стоят 200 €$ при любом исходе.")
                    if (!threat && !backup && !publication && request.text("kind") != "death") Counter("Потратить удачу", luck, 0..values["luck"].objectValue()["current"].number().coerceIn(0,20)) { luck = it }
                    if (request["dv"]!=null) ShareValueRow("Сложность",request.text("dv"))
                    if (request.redOptionalDifficulty() || manualDifficulty) ShareLabeledField(difficulty, {
                        difficulty = it.filter(Char::isDigit).take(3)
                    }, "Сложность", hint = if (manualDifficulty) "Результат защиты цели" else "необязательно")
                    if (difficulty.isNotBlank() && !valid) ShareHint("Сложность должна быть от 0 до 200.")
                }
            },
            confirmButton = { ShareButton({
                roll(redRollOptions(request,luck,values["luck"].objectValue()["current"].number(),
                    modifier,difficulty.toIntOrNull()))
            }, enabled = allowed && valid, busy = action.busy) { Text("Бросить") } },
            dismissButton = { ShareTextButton({ command = null }, enabled = !action.busy) { Text("Отмена") } })
    }
    result?.let { r ->
        val notices = LocalNotices.current
        var expanded by remember(r) { mutableStateOf(false) }
        DisposableEffect(r) {
            val message = listOfNotNull(
                r["dice"].arrayValue().joinToString(" + ") { it.jsonPrimitive.content }.takeIf(String::isNotBlank),
                r.text("effect").takeIf(String::isNotBlank),
                redWeaponOutcome(r).takeIf(String::isNotBlank),
                (r["success"] as? JsonPrimitive)?.booleanOrNull?.let { if (it) "Успех" else "Провал" },
            ).joinToString(" · ")
            val card = AppNotice(r.text("title"), message, r.text("total"), action = "Открыть результат",
                open = { expanded = true })
            notices.post(card)
            onDispose { notices.dismiss(card) }
        }
        if (!expanded) return@let
        ShareDialog(onDismissRequest = { result = null }, title = { ShareHeading(r.text("title")) },
            text = {
                Column {
                    Display(r.text("total"), 42f)
                    ShareHint("Кубики · " + r["dice"].arrayValue().joinToString(" · ") { it.jsonPrimitive.content })
                    if (r["opponentTotal"].number()!=0 || r["opponentDice"].arrayValue().isNotEmpty())
                        ShareValueRow("Противник",r.text("opponentTotal"))
                    if (r["dv"].number()>0) ShareValueRow("Сложность",r.text("dv"))
                    if (r["damage"].number()>0 && r["damageOptions"]==null) ShareValueRow("Урон",r.text("damage"))
                    redWeaponOutcome(r).takeIf(String::isNotBlank)?.let { ShareHint(it) }
                    r.text("effect").takeIf { it.isNotBlank() }?.let { Text(it) }
                    if (r["success"] is JsonPrimitive) Text(if (r["success"] == JsonPrimitive(true)) "Успех" else "Провал")
                }
            }, confirmButton = { ShareButton({ result = null }) { Text("Готово") } })
    }
}
