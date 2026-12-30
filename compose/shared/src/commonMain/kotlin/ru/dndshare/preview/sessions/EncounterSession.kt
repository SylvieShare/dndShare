package ru.dndshare.preview.sessions

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.dndshare.client.character.*
import ru.dndshare.client.session.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

/** A single version and mutation gate for the stage, the plot and the reserve drawer. */
internal class EncounterSession(
    val view: SessionView, val participants: List<JsonObject>, val state: EncounterSelection,
    private val repo: Encounters, val request: Request<EncounterSnapshot>, private val queued: Request<List<SheetPacket>>,
    private val action: Action, private val notices: NoticeCenter, private val challenges: EncounterChallenges,
    val experienceQueue: Request<List<ExperienceBatch>>, private val experience: RosterExperience,
    private val impacts: EncounterImpacts, private val damageQueue: Request<List<PendingImpact>>,
    val redRules: Request<RedEncounterRules>?,val defenses:Request<Library>?,
    private val pending: Request<List<PendingChallenge>>, private val catalogue: Catalogue, private val engine: SheetEngine,
) {
    val visibleChallenge get() = pending.value?.singleOrNull()?.takeIf { it.results.isNotEmpty() }?.document() ?: board?.challenge
    val needsAttention get() = experienceQueue.value?.isNotEmpty() == true || damageQueue.value?.isNotEmpty() == true || pending.value?.isNotEmpty() == true || action.error != null || queued.value?.isNotEmpty() == true || request.failure != null
    val ready get() = !experienceQueue.loading && damageQueue.value?.isEmpty() == true && !damageQueue.loading &&
        pending.value?.isEmpty() == true && !pending.loading && request.value != null && queued.value?.isEmpty() == true &&
        !queued.loading && !action.busy && !request.loading
    val board = request.value?.board?.reconcile(participants)
    private val snapshot = request.value

    private suspend fun write(block: suspend () -> EncounterSnapshot): EncounterSnapshot {
        try {
            return block().also { request.value = it }
        } catch (problem: Problem) {
            if (problem.status in setOf(401, 403, 404)) request.value = null
            if (problem.status != 0 || repo.pending(view)?.patches?.isEmpty() == true) request.retry()
            throw problem
        } finally { queued.retry() }
    }

    fun award(ids: Set<String>, amount: Int) = awardCommand { experience.award(view,ids,amount) }

    fun retryAward(batch: ExperienceBatch) = awardCommand { experience.retry(view,batch) }

    fun stopAward(batch: ExperienceBatch) {
        action.run {
            try { experience.stop(view,batch) } finally { experienceQueue.retry() }
        }
    }

    private fun awardCommand(job: suspend () -> ExperienceBatch) {
        if (!ready) return
        state.experienceResult = null
        action.run {
            try {
                val batch = job()
                if (batch.remaining.isEmpty()) state.experienceResult =
                    "Начислено · ${batch.total} из ${batch.total} · +${batch.amount} " +
                        if (view.session.systemName == "Cyberpunk") "IP" else "опыта"
            } finally { experienceQueue.retry() }
        }
    }

    fun damage(targets: List<JsonObject>, amount: Int, red: JsonObject? = null) {
        if (ready) applyImpact(true) { impacts.damage(view, targets, amount, red) }
    }

    fun damageNpc(row: JsonObject, amount: Int, options:JsonObject?=null) {
        if (ready) applyImpact(false) { impacts.damage(view, impacts.targets(view, listOf(row)), amount, options) }
    }

    private fun applyImpact(show: Boolean, job: suspend () -> ImpactReceipt) {
        action.run {
            try {
                write {
                    val receipt = job()
                    for (result in receipt.results) {
                        val target = result["target"].objectValue()
                        if (target.text("kind") != "character") continue
                        val id = target.text("charUuid")
                        if (receipt.replayed) {
                            state.confirmedHealth.remove(id)
                            continue
                        }
                        val member = participants.firstOrNull { it.text("charUuid") == id } ?: continue
                        val after = result["after"].objectValue()
                        val pools = HealthPools(after["current"].number(), after["max"].number(), after["temp"].number())
                        if (pools.maximum > 0) state.confirmedHealth[id] = member to pools
                    }
                    if (show && receipt.results.isNotEmpty())
                        state.impactSummary = ImpactSummary(receipt.results,receipt.replayed)
                    receipt.snapshot
                }
            } finally { damageQueue.retry() }
        }
    }

    @Composable
    fun DamageFeedback() {
        Feedback(action)
        if (damageQueue.failure != null) ShareTextButton(damageQueue::retry) { Text("Проверить отправку урона") }
        damageQueue.value?.singleOrNull()?.let { command ->
            ShareHint(if (command.committed) "Урон нанесён. Обновите состояние боя."
                else "Урон не подтверждён. Повтор сохранит исходный состав целей.")
            ShareButton({ applyImpact(true) { impacts.retry(view, command) } },
                enabled = !action.busy && !damageQueue.loading) {
                Text(if (command.committed) "Обновить бой" else "Проверить применение")
            }
        }
    }

    fun challenge(ids: Set<String>, ability: String, title: String, save: Boolean, mode: String = "") {
        if (!ready || board == null || snapshot == null || snapshot != request.value) return
        val rows = board.rows.filter { it.text("uid") in ids && it.text("position") != "dead" }
        if (rows.isEmpty()) return
        state.rollingAgain = mode.isNotBlank()
        state.rollingSave = save
        state.rollingTitle = title
        executeChallenge(rows.mapTo(mutableSetOf()) { it.text("uid") }) {
            val rolls = prepareChallenge(rows, participants, ability, title, save, view.session.systemName == "Cyberpunk",
                catalogue, engine, if (mode.isBlank()) null else requireNotNull(board.challenge), mode)
            challenges.start(view.copy(participants = participants), snapshot, ability, save, rolls)
        }
    }

    private fun executeChallenge(ids: Set<String>, run: suspend () -> ChallengeReceipt) {
        action.run {
            state.rolling = ids
            state.challengeError = null
            try {
                write {
                    val receipt = run()
                    if (receipt.rejected.isNotEmpty()) state.challengeError =
                        "Без результата · " + receipt.rejected.size + ". Остальные броски сохранены."
                    receipt.snapshot
                }
            } finally {
                state.rolling = emptySet()
                pending.retry()
            }
        }
    }

    fun refresh() {
        if (!action.busy) { request.retry(); queued.retry() }
    }

    fun effectRoll(target: NpcEffectTarget, binding: StatusRollBinding) {
        if (!ready || snapshot == null || request.value != snapshot || board == null) return
        action.run {
            if (binding.action == "damage") {
                val roll = target.damageRoll()
                val next = target.resolve(board,binding,roll.result.total)
                write { repo.apply(view,snapshot,next,listOf(roll.event())) }
                showRoll(roll)
            } else {
                val save = target.prepareEffectSave(binding,catalogue,engine)
                if (request.value != snapshot) throw Problem(409,"Сцена изменилась. Откройте эффект заново.")
                var result: EncounterRoll? = null
                write { repo.effectSave(view,snapshot,save) { result = it } }
                result?.let(::showRoll)
            }
        }
    }

    private fun showRoll(entry: EncounterRoll) {
        val result = entry.result
        notices.roll(entry.actor.name + " · " + result.title,
            DiceResult(result.expression,result.rolls,result.total,result.parts,result.byType))
    }

    /** The first pass collects identities without rolling. Repeat the pure transition against
     * the same immutable board with the prepared results, then save the command once. */
    fun withInitiative(change: ((JsonObject) -> Int) -> EncounterBoard) {
        if (!ready || snapshot == null || request.value != snapshot) return
        val targets = linkedMapOf<String,JsonObject>()
        val draft = change { row -> targets[row.text("uid")] = row; 0 }
        if (targets.isEmpty()) { apply(draft); return }
        action.run {
            val rolls = prepareInitiatives(view, participants, targets.values.toList(), catalogue, engine)
            val actual = change { rolls.getValue(it.text("uid")).result.total }
            if (request.value != snapshot) throw Problem(409, "Состав боя изменился. Повторите действие.")
            write { repo.apply(view, snapshot, actual, rolls.values.map { it.event() }) }
            rolls.values.forEach(::showRoll)
        }
    }

    suspend fun revivalHealth(player: JsonObject): HealthPools {
        val data = player["data"].objectValue()
        val values = data["values"].objectValue()
        require(player["canOpenSheet"] == JsonPrimitive(true))
        if (data.text("system") == "cyberpunk-red") {
            val health = values["health"].objectValue()
            require(health["current"] is JsonPrimitive)
            val rules = redRules?.value ?: catalogue.redEncounterRules()
            val current = if (health["dead"] == JsonPrimitive(true)) 0 else health["current"].number()
            return HealthPools(current.coerceAtLeast(0),rules.modifiers(values,engine).maximum,0)
        }
        val hp = values["hp"].objectValue()
        require(hp["current"] is JsonPrimitive)
        val items = catalogue.sheetItems(catalogue.referenceIds(data))
        val maximum = DndDerivedValues(CharacterSheet("DND5",0,data,0),items).evaluate(engine).hpMaximum()
        return HealthPools(hp["current"].number().coerceAtLeast(0),maximum,hp["temp"].number().coerceAtLeast(0))
    }

    fun revive(player: JsonObject, uid: String, hp: Int) {
        if (!ready || snapshot == null || request.value != snapshot || player !in participants) return
        action.run { write { repo.revive(view, snapshot, player, uid, hp) } }
    }

    fun apply(next: EncounterBoard, home: String? = null, renameIn:ReserveArea?=null) {
        if (!ready || snapshot == null || request.value != snapshot) return
        action.run {
            val actual = write { repo.apply(view, snapshot, next) }
            if (home != null) {
                val reserves=EncounterReserves(actual.board)
                state.home=reserves.resolve(home)
                if (renameIn!=null && state.home!=DefaultReserve)
                    state.rename=ReserveRename(renameIn,reserves.tabs.first { it.id==state.home })
            }
        }
    }

    suspend fun importBlock(block: JsonObject, items: Map<Long, CatalogueItem>) {
        if (!ready || board == null || snapshot == null || snapshot != request.value)
            throw Problem(409, "Обновите бой перед добавлением.")
        val next = try {
            board.addToReserve(EncounterReserves(board).resolve(state.home)) {
                it.importBlock(block, items, view.session.settings.autoRollNpcHp())
            }
        } catch (error: IllegalArgumentException) {
            throw Problem(400, error.message ?: "Проверьте существ.")
        }
        write { repo.apply(view, snapshot, next) }
    }

    @Composable
    fun FeedbackPanel() {
        ExperienceFeedback(this)
        DamageFeedback()
        state.challengeError?.let { ShareHint(it) }
        if (pending.failure != null) ShareTextButton(pending::retry) { Text("Проверить испытание") }
        pending.value?.singleOrNull()?.let { batch ->
            ShareHint("Испытание не завершено. Подтверждено · " + batch.results.size + " / " + batch.entries.size)
            ShareButton({
                state.rollingAgain = batch.previous != null
                state.rollingTitle = batch.ability
                state.rollingSave = batch.savingThrow
                executeChallenge(batch.entries.map { it.roll.actor.uid }.toSet() - batch.results.keys - batch.rejected) {
                    challenges.retry(view, batch)
                }
            }, enabled = !action.busy && !pending.loading) { Text("Продолжить испытание") }
        }
        if (queued.failure != null) ShareTextButton(queued::retry) { Text("Проверить очередь боя") }
        queued.value?.singleOrNull()?.let { packet ->
            val eventsOnly = packet.patches.isEmpty() && packet.metadata.isNotEmpty()
            ShareHint(if (packet.waitingForRevival) "Возвращение игрока ещё не подтверждено. Повтор не изменит хиты дважды."
                else if (packet.waitingForSave) "Ждём подтверждения спасброска. Повтор сохранит тот же d20."
                else if (eventsOnly) "Бой сохранён. Осталось подтвердить броски в хронике · " + packet.metadata.size
                else "Изменение боя ещё не подтверждено. Повтор не создаст вторую команду.")
            ShareButton({ action.run { write { repo.retry(view) } } }, busy = action.busy) {
                Text(if (packet.waitingForRevival) "Проверить возвращение" else if (packet.waitingForSave) "Проверить спасбросок" else if (eventsOnly) "Проверить хронику" else "Проверить сохранение")
            }
        }
    }
}

@Composable
internal fun rememberEncounter(view: SessionView, participants: List<JsonObject>, state: EncounterSelection, polling: Boolean): EncounterSession {
    require(view.master)
    val space = LocalSpace.current
    val repo = space.encounters
    val engine = LocalSheetEngine.current
    val notices = LocalNotices.current
    val experienceQueue = rememberRequest(space, view.session.uuid) { listOfNotNull(space.experience.pending(view)) }
    val damageQueue = rememberRequest(space, view.session.uuid) { listOfNotNull(space.impacts.pending(view)) }
    val pending = rememberRequest(space, view.session.uuid) { listOfNotNull(space.challenges.pending(view)) }
    val request = rememberRequest(repo, view.session.uuid) { repo.load(view) }
    val queued = rememberRequest(repo, view.session.uuid) { listOfNotNull(repo.pending(view)) }
    val action = rememberAction()
    val redRules = rememberRedRules(view, participants)
    val defenses=rememberDefenseLibrary(view,participants)
    val desk = remember(view, participants, request, request.value, state, engine, notices, redRules, defenses) {
        EncounterSession(view, participants, state, repo, request, queued, action, notices, space.challenges, experienceQueue, space.experience, space.impacts, damageQueue, redRules, defenses, pending, space.catalogue, engine)
    }
    LaunchedEffect(participants) {
        val members = participants.associateBy { it.text("charUuid") }
        val outdated = state.confirmedHealth.filter { (id, value) -> members[id] != value.first }.keys
        for (id in outdated) state.confirmedHealth.remove(id)
    }
    LaunchedEffect(request, polling) {
        while (polling) {
            delay(6000)
            if (!desk.ready) continue
            val before = request.value
            try {
                val fresh = repo.load(view)
                if (desk.ready && request.value == before && (before == null || fresh.version > before.version ||
                    fresh.version == before.version && fresh.data["sheetInitiativeCursor"] != before.data["sheetInitiativeCursor"]))
                    request.value = fresh
            } catch (problem: Problem) {
                if (problem.status in setOf(401, 403, 404)) {
                    request.value = null
                    request.failure = problem.explanation()
                }
            } catch (e: Exception) { e.explanation() }
        }
    }
    return desk
}
