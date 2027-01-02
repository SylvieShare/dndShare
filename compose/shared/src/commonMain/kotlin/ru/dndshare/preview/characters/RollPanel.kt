package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal data class StatTarget(
    val id: String,
    val skill: String? = null,
    val save: Boolean = false,
    val bounds: androidx.compose.ui.unit.IntRect? = null,
    val restoreFocus: FocusRequester? = null,
)
internal data class Offer(val request: SheetRollRequest, val mode: String, val stat: StatTarget? = null)
internal data class SpellAttackOffer(val readout: SpellReadout, val unprepared: Boolean, val circle: Int? = null)
internal class ResultCard(
    val roll: SheetRollResult, val session: String?, val dc: Int? = null,
    val record: SheetRollRecord? = null, val previousTotal: Int? = null,
    val formula:SheetRollRequest?=null,val actionId:String="",
    val threshold: Int = 20, val waiting: AppNotice? = null,
)

internal class RollPanelState(linkedSession:String? = null) {
    var offer by mutableStateOf<Offer?>(null)
    var spellAttack by mutableStateOf<SpellAttackOffer?>(null)
    var notice by mutableStateOf<SaveAnnouncement?>(null)
    var result by mutableStateOf<ResultCard?>(null)
    var details by mutableStateOf<ResultCard?>(null)
    var pending by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var applying by mutableStateOf(false)
    var applicationUpdate by mutableIntStateOf(0)
    var visibleConcentration by mutableStateOf<String?>(null)
    var concentrationRevision by mutableIntStateOf(0)
    var applicationResult by mutableStateOf<JsonObject?>(null)
    var chosen by mutableStateOf(linkedSession)
    fun prompt(request: SheetRollRequest, mode: String = request.manualMode, stat: StatTarget? = null) {
        if (!pending && !busy && !applying) {
            spellAttack = null
            offer = Offer(request, mode, stat)
        }
    }
    fun promptSpellAttack(readout: SpellReadout, unprepared: Boolean, circle: Int? = null) {
        if (!pending && !busy && !applying) {
            offer = null
            spellAttack = SpellAttackOffer(readout, unprepared, circle)
        }
    }
}

@Composable
internal fun SheetRollPanel(
    id: String, editor: SheetEditor, derived: DndDerivedValues, sessions: Request<List<CharacterSession>>,
    sharing:FormulaSharing?, loaded: (SavedSheet) -> Unit,
) {
    val space = LocalSpace.current
    val rolls = editor.rolls
    val remote = space.d20Rolls
    val pending = rememberRequest(id,space,editor.owner) {
        if (editor.owner) remote.pending(id) ?: buildJsonObject {} else buildJsonObject {}
    }
    LaunchedEffect(pending.value) { rolls.pending = !pending.value.isNullOrEmpty() }
    val action = rememberAction()
    val notices = LocalNotices.current
    var waiting by remember(rolls) { mutableStateOf<AppNotice?>(null) }
    DisposableEffect(rolls) { onDispose { waiting?.let(notices::dismiss) } }
    val list = sessions.value.orEmpty()
    val destination = rolls.chosen ?: editor.eventSession
    val selected = list.selectedSession(destination)
    fun perform(request: SheetRollRequest?,mode: String,originalSession: CharacterSession? = null,
                repeat: SheetRollRecord? = null, trigger: String = "") {
        if (action.busy) return
        action.run {
            rolls.busy = true
            try {
                if (request != null && request.formula == null) {
                    val modeNow = automaticRollMode(mode, rollEffects(derived, request).first)
                    val faces = List(if (modeNow == "normal") 1 else 2) { 1 }
                    waiting = AppNotice(request.title, "", "…", pendingRoll = true,
                        parts = d20Parts(faces, null, request.bonus - derived.d20Exhaustion(request)))
                    notices.post(requireNotNull(waiting))
                }
                val session = if (request != null && request.formula == null && repeat == null && editor.owner) {
                    space.characters.rollSession(id, destination)
                } else originalSession
                val status = request?.statusAction?.let { statusSaveOutcomes(derived.sheet,derived.items,it) }
                val dc = status?.dc ?: if (request==null) remote.pending(id)?.get("statusSave").objectValue()["dc"].number().takeIf { it>0 } else null
                val retry = repeat?.let {
                    require(it == rolls.result?.record && it.sessionUuid == session?.uuid) { "Откройте последний бросок." }
                    repeatD20(derived.sheet,derived.items,it,trigger,editor.owner)
                }
                val useKey = request?.weaponOptions?.text("useKey").orEmpty()
                val start = if (request != null && useKey.isNotBlank() && repeat == null) {
                    require(editor.owner && request.kind == "attack")
                    startWeaponUse(derived.sheet, request.targetUid, useKey, derived.items, derived.metadata)
                } else null
                val plan = retry?.plan ?: request?.takeIf { it.formula == null }?.let {
                    val actual = if (start == null) it else it.copy(eventData = JsonObject(it.eventData + buildJsonObject {
                        put("weaponUseId", start.event.text("id"))
                        put("resourceSpent", start.cost)
                    }))
                    prepareD20Roll(actual, derived, mode)
                }
                val changes = retry?.cost ?: plan?.let {
                    val ending = attackCompletion(derived.sheet, derived.items, it.request, editor.owner, repeat != null)
                    val patches = start?.patches.orEmpty() + ending?.patches.orEmpty()
                    if (patches.isNotEmpty()) createSheetEdit(derived.sheet.data, patches) else null
                }
                val candidates = if (plan != null && repeat==null && status==null && plan.request.repeatable)
                    rollTriggerCandidates(derived.sheet,derived.items,plan.request,editor.owner) else emptyList()
                val rolled = if (request != null && session == null) {
                    val roll = if (plan==null) rollSheet(request,derived,mode) else drawPreparedD20(plan)
                    if (status!=null) editor.recordSave(status,roll.total)
                    val patches = changes?.patches.orEmpty().toMutableList()
                    if (plan != null && plan.request.eventData.text("weaponUseId").isNotBlank()) {
                        val paid = derived.sheet.copy(data = applySheetPatches(derived.sheet.data, patches))
                        patches.add(weaponAttackReceipt(paid, plan.request, start, roll))
                    }
                    if (patches.isNotEmpty()) loaded(space.characters.edit(id, editor.saved, patches))
                    roll
                } else {
                    val (roll,saved) = remote.d20(id,if (request == null) null else derived.sheet,session,plan,status,changes,start)
                    loaded(saved)
                    roll
                }
                val record = if (plan!=null && candidates.isNotEmpty()) SheetRollRecord(
                    id=kotlin.uuid.Uuid.random().toString(),request=plan.request,result=rolled,
                    prepared=plan,triggers=candidates,completedAt=kotlin.time.Clock.System.now().toEpochMilliseconds(),
                    sessionUuid=session?.uuid,
                ) else null
                rolls.result = ResultCard(rolled,session?.name ?: if (request == null) "Сессия" else null,
                    dc, record, repeat?.result?.total, threshold = request?.criticalThreshold ?: 20,
                    waiting = waiting)
                waiting = null
                rolls.offer = null
                rolls.spellAttack = null
            } catch (problem: Problem) {
                if (problem.status == 409) space.characters.cached(id)?.let(loaded)
                throw problem
            } catch (input: IllegalArgumentException) {
                throw Problem(409,input.message ?: "Проверьте выбранное действие.")
            } catch (problem: IllegalStateException) {
                if (problem is kotlinx.coroutines.CancellationException) throw problem
                throw Problem(409,problem.message ?: "Действие больше недоступно.")
            } finally {
                waiting?.let(notices::dismiss)
                waiting = null
                rolls.busy = false
                val saved = remote.pending(id)
                rolls.pending = saved != null
                pending.value = saved ?: buildJsonObject {}
                if (saved != null) {
                    rolls.offer = null
                    rolls.spellAttack = null
                    rolls.result = null
                    rolls.details = null
                }
            }
        }
    }

    if (sharing!=null) {
        val notice=rolls.notice
        if (notice!=null) SpellSaveDialog(notice,sharing,sessions,selected,{ rolls.chosen=it }) { rolls.notice=null }
        else if (rolls.details?.formula==null) PendingFormulaNotice(sharing)
    }
    if (rolls.pending) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp),verticalAlignment = Alignment.CenterVertically) {
            ShareHint("Ожидаем результат броска в сессии.",Modifier.weight(1f))
            ShareTextButton({ perform(null,"auto",null) },enabled = !action.busy) { Text("Получить") }
        }
        Feedback(action)
    }

    var editing by remember(id) { mutableStateOf<StatTarget?>(null) }
    editing?.let { target ->
        if (editor.canEdit) StatEditor(editor, derived, target.id, target.skill, target.save) { editing = null }
    }

    rolls.spellAttack?.let { spell ->
        if (!action.busy) key(spell) {
            val canRoll = !pending.loading && pending.failure == null && !rolls.pending &&
                (!editor.owner || editor.enabled)
            SpellRollDialog(derived, spell.readout, null, spell.unprepared, canRoll, spell.circle,
                close = { action.error = null; rolls.spellAttack = null },
                feedback = { Feedback(action) }) { request ->
                perform(request, request.manualMode)
            }
        }
    }

    rolls.offer?.let { offer ->
        var mode by remember(offer) { mutableStateOf(offer.mode) }
        val request = offer.request
        val (effects,labels) = remember(derived,request) { rollEffects(derived,request) }
        val resolution = resolveRollMode(mode,effects)
        val effective = resolution.mode
        val canRoll = !pending.loading && pending.failure == null && !rolls.pending &&
            (!editor.owner || editor.enabled)
        fun close() { if (!action.busy) { action.error = null; rolls.offer = null } }
        if (action.busy) return@let
        if (request.kind == "attack" && request.weaponOptions != null && request.targetUid.isNotBlank()) {
            val entry = derived.sheet.values["weapon"].arrayValue().firstOrNull {
                it.objectValue().text("uid") == request.targetUid
            }?.objectValue()
            val weapon = entry?.let { weaponReadout(derived.sheet, it, derived.items, derived.metadata) }
            if (weapon == null) {
                ActionMenu(onDismissRequest = ::close, title = { ShareHeading("Оружие недоступно") },
                    text = { ShareHint("Откройте актуальную карточку оружия.") },
                    confirmButton = { ShareTextButton(::close) { Text("Закрыть") } })
                return@let
            } else {
                AttackOptions(editor, derived, weapon, false, ::close, canRoll && !action.busy,
                    feedback = { Feedback(action) }, submit = { perform(it, it.manualMode) },
                    initial = WeaponRollOptions(useKey = request.weaponOptions?.text("useKey").orEmpty()))
                return@let
            }
        }
        val preset = PresetAction.entries.firstOrNull { it.title == request.title && request.kind == "attack" }
        if (preset != null) {
            var excluded by remember(offer) { mutableStateOf(request.excludedBonuses) }
            val chosen = request.copy(excludedBonuses = excluded)
            FormDialog(onDismissRequest = ::close, scrollable = true,
                title = { ShareHeading("Атака · " + request.title) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        AttackPreview(derived, chosen, presetAttackSources(presetAction(derived, preset)), mode,
                            { mode = it }, { excluded = it })
                        Feedback(action)
                    }
                },
                confirmButton = { ShareButton({ perform(chosen, mode) }, enabled = canRoll, busy = action.busy) { Text("Бросить") } },
                dismissButton = { ShareTextButton(::close) { Text("Отмена") } })
            return@let
        }
        if (offer.stat != null) {
            StatRollMenu(
                derived, offer, resolution, action.busy,
                canRoll = canRoll,
                edit = if (editor.owner && editor.enabled) ({ close(); editing = offer.stat }) else null,
                changeMode = { mode = it }, close = ::close,
                extra = {
                    pending.failure?.let { ShareTextButton(pending::retry) { Text("Проверить предыдущий бросок") } }
                    Feedback(action)
                },
                roll = { chosen -> perform(chosen, mode) },
            )
            return@let
        }
        ActionMenu(onDismissRequest = ::close,title = { ShareHeading(request.title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val dice = if (effective == "normal") "1d20" else "2d20"
                    DiceExpression(dice + signed(request.bonus - derived.d20Exhaustion(request)), Share.colors.highlight)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for ((key,title) in rollModes) ShareChip(key == mode,{
                            mode = if (mode == key) "auto" else key
                        },enabled = !action.busy) { Text(title) }
                    }
                    if (mode == "auto") ShareHint("По эффектам · " + rollModes.getValue(effective))
                    for (label in labels) ShareHint(label)
                    if (editor.owner && request.kind=="attack") {
                        val ending=derived.sheet.values["states"].arrayValue().mapNotNull {
                            derived.items[it.objectValue()["effect_id"].referenceId()]?.takeIf { effect ->
                                effect.endsOnAttack()
                            }?.name
                        }.distinct()
                        if (ending.isNotEmpty()) {
                            ShareHint(if (ending.size==1) "После атаки закончится эффект «"+ending.first()+"»."
                                else "После атаки закончатся эффекты "+ending.joinToString { "«"+it+"»" }+".")
                            ShareHint("Состояния изменятся и при броске на устройстве.")
                        }
                    }
                    if (request.criticalThreshold < 20 && request.kind == "attack")
                        ShareHint("Критическое попадание от " + request.criticalThreshold)
                    pending.failure?.let { ShareTextButton(pending::retry) { Text("Проверить предыдущий бросок") } }
                    Feedback(action)
                }
            },
            confirmButton = { ShareButton({ perform(request, mode) }, enabled = canRoll, busy = action.busy) {
                Text("Бросить")
            } },
            dismissButton = { ShareTextButton(::close,enabled = !action.busy) { Text("Отмена") } })
    }

    SheetRollResults(rolls,sharing,list,selected,action) { result ->
        result.record?.takeIf { result === rolls.result }?.let { record ->
            val original = list.firstOrNull { it.uuid==record.sessionUuid }
            val unavailable = record.sessionUuid!=null && original==null
            var confirm by remember(record.id) { mutableStateOf<String?>(null) }
            for (item in record.actions()) {
                val paid = item.useKey.isNotEmpty()
                val checked = item.key==confirm
                val disabled = unavailable || action.busy || rolls.pending || rolls.applying ||
                    ((paid || original!=null) && (!editor.enabled || editor.saved.pending))
                if (checked && paid) ShareHint("На переброс будет потрачен ресурс предмета.")
                ShareSecondaryButton({
                    if (paid && !checked) confirm=item.key
                    else perform(record.request,requireNotNull(record.prepared).mode,original,record,item.key)
                },enabled=!disabled) {
                    Text(if (checked && paid) "Подтвердить переброс" else item.label)
                }
            }
            if (unavailable) ShareHint("Исходная сессия недоступна.")
            Feedback(action)
        }
    }
}

/** Shared result surface. Only the d20 panel can supply resource-consuming rerolls. */
@Composable
internal fun SheetRollResults(
    rolls:RollPanelState,sharing:FormulaSharing?,list:List<CharacterSession>,selected:CharacterSession?,
    action:Action?=null,repeatActions:@Composable (ResultCard)->Unit={},
) {
    val notices=LocalNotices.current
    val history = remember(rolls) { mutableListOf<AppNotice>() }
    DisposableEffect(rolls) { onDispose { notices.entries.removeAll(history.toSet()) } }
    rolls.result?.let { result ->
        val roll = result.roll
        LaunchedEffect(result) {
            val message = listOfNotNull(
                rollModes[roll.mode]?.takeIf { roll.mode != "normal" },
                roll.expression.takeIf { roll.parts.isEmpty() && roll.rolls.isEmpty() && it.isNotBlank() },
                result.dc?.let { if (roll.total >= it) "Успех · Сл $it" else "Провал · Сл $it" },
                result.session,
            ).joinToString(" · ")
            val entry = AppNotice(roll.title, message, roll.total.toString(),
                action = when {
                    result.record != null -> "Открыть переброс"
                    result.formula != null && sharing != null -> "Открыть отправку в хронику"
                    else -> "Открыть результат"
                }, open = { rolls.details = result }, parts = roll.displayParts(),
                outcome = if (result.formula == null) sheetOutcome(roll, result.threshold) else null)
            rolls.details = null
            history.removeAll { it !in notices.entries }
            val slot = result.waiting
            if (slot != null && slot in notices.entries) {
                slot.resolved = entry
                history.add(slot)
            } else {
                history.add(entry)
                notices.post(entry)
            }
        }
    }
    rolls.details?.let { result ->
        val roll = result.roll
        fun close() { if (action?.busy!=true && sharing?.action?.busy!=true) { rolls.details=null;action?.error=null } }
        ShareDialog(onDismissRequest = ::close,title = { ShareHeading(roll.title) },text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RollDetailsFields(result)
                if (sharing!=null && result.formula!=null) {
                    ShareFormula(sharing,result,list,selected) { rolls.chosen=it }
                }
                result.previousTotal?.let { ShareHint("До переброса · $it") }
                repeatActions(result)
            }
        },confirmButton = { ShareButton(::close,enabled=action?.busy!=true && sharing?.action?.busy!=true) { Text("Готово") } })
    }
}

private val rollModes = mapOf("auto" to "Авто","normal" to "Обычно","advantage" to "Преимущество","disadvantage" to "Помеха")

@Composable
internal fun RollDetailsFields(result:ResultCard) {
    val roll=result.roll
    Display(roll.total.toString(),54f)
    result.dc?.let { dc ->
        val passed=roll.total>=dc
        Text((if (passed) "Успех" else "Провал")+" · Сл $dc",color=if (passed) Share.colors.success else Share.colors.danger)
    }
    if (result.formula==null && roll.mode in rollModes) ShareHint(rollModes.getValue(roll.mode))
    if (roll.parts.isNotEmpty()) RolledDice(roll.parts, limit = 32)
    else if (roll.rolls.isNotEmpty()) FallbackRollDice(roll)
    if (roll.rolls.size > 32) Text("Кости · " + roll.rolls.joinToString("  /  "))
    if (roll.selected != null && roll.rolls.size > 1) Text("Выбрано · " + roll.selected)
    if (roll.bonus != 0) Text("Бонус · " + signed(roll.bonus))
    if (roll.expression.isNotBlank()) ShareHint(roll.expression)
    for (line in roll.sources.distinct()) ShareHint(line)
    roll.karmicDice?.let { ShareHint("Кармические кубики · " + it.text("before") + " → " + it.text("after")) }
    result.session?.let { ShareHint("Хроника · $it") }
}
