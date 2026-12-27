package ru.dndshare.preview.sessions

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.dndshare.client.character.SheetEngine
import ru.dndshare.client.session.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

/** A single version and mutation gate for the stage, the plot and the reserve drawer. */
internal class EncounterSession(
    val view: SessionView, val participants: List<JsonObject>, val state: EncounterSelection,
    private val repo: Encounters, val request: Request<EncounterSnapshot>, private val queued: Request<Boolean>,
    private val action: Action, private val challenges: EncounterChallenges,
    private val pending: Request<List<PendingChallenge>>, private val catalogue: Catalogue, private val engine: SheetEngine,
) {
    val visibleChallenge get() = pending.value?.singleOrNull()?.takeIf { it.results.isNotEmpty() }?.document() ?: board?.challenge
    val needsAttention get() = pending.value?.isNotEmpty() == true || action.error != null || queued.value == true || request.failure != null
    val ready get() = pending.value?.isEmpty() == true && !pending.loading && request.value != null && queued.value == false && !queued.loading && !action.busy && !request.loading
    val board = request.value?.board?.reconcile(participants)
    private val snapshot = request.value

    private suspend fun write(block: suspend () -> EncounterSnapshot): EncounterSnapshot {
        try {
            return block().also { request.value = it }
        } catch (problem: Problem) {
            if (problem.status in setOf(401, 403, 404)) request.value = null
            if (problem.status != 0) request.retry()
            throw problem
        } finally { queued.retry() }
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

    fun apply(next: EncounterBoard, home: String? = null) {
        if (!ready || snapshot == null || request.value != snapshot) return
        action.run {
            val actual = write { repo.apply(view, snapshot, next) }
            if (home != null) state.home = EncounterReserves(actual.board).resolve(home)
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
        Feedback(action)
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
        if (queued.value == true) {
            ShareHint("Изменение боя ещё не подтверждено. Повтор не создаст вторую команду.")
            ShareButton({ action.run { write { repo.retry(view) } } }, busy = action.busy) { Text("Проверить сохранение") }
        }
    }
}

@Composable
internal fun rememberEncounter(view: SessionView, participants: List<JsonObject>, state: EncounterSelection, polling: Boolean): EncounterSession {
    require(view.master)
    val space = LocalSpace.current
    val repo = space.encounters
    val engine = LocalSheetEngine.current
    val pending = rememberRequest(space, view.session.uuid) { listOfNotNull(space.challenges.pending(view)) }
    val request = rememberRequest(repo, view.session.uuid) { repo.load(view) }
    val queued = rememberRequest(repo, view.session.uuid) { repo.pending(view) != null }
    val action = rememberAction()
    val desk = remember(view, participants, request, request.value, state, engine) {
        EncounterSession(view, participants, state, repo, request, queued, action, space.challenges, pending, space.catalogue, engine)
    }
    LaunchedEffect(request, polling) {
        while (polling) {
            delay(6000)
            if (desk.ready) request.retry()
        }
    }
    return desk
}
