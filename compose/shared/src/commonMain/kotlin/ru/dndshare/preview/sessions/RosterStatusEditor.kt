package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal sealed interface RosterStatusFocus {
    val character: String

    fun matches(values: JsonObject): Boolean

    data class Effect(override val character: String, val original: JsonObject) : RosterStatusFocus {
        private val uid = original.text("uid")
        val effect = requireNotNull(original["effect_id"].referenceId())

        override fun matches(values: JsonObject) =
            values["states"].arrayValue().singleOrNull { it.objectValue().text("uid") == uid } == original
    }

    data class Condition(override val character: String, val kind: DndCondition, val original: JsonElement?) : RosterStatusFocus {
        override fun matches(values: JsonObject) = values[kind.field] == original
    }
}

@Composable
internal fun RosterStatusEditor(
    view: SessionView, players: List<JsonObject>, focus: RosterStatusFocus, refresh: () -> Unit, close: () -> Unit,
) {
    val player = players.singleOrNull { it.text("charUuid") == focus.character }
    val space = LocalSpace.current
    val offline = LocalOffline.current
    val grant = remember(space, view.session.uuid, focus) {
        space.characters.masterSheet(focus.character, view.session.uuid)
    }
    val revoked by grant.revoked.collectAsState()
    if (!view.master || player?.get("canOpenSheet") != JsonPrimitive(true) || revoked) {
        FormDialog(close, title = { ShareHeading("Доступ к состоянию закрыт") },
            confirmButton = { ShareTextButton(close) { Text("Закрыть") } })
        return
    }

    val request = rememberRequest(grant) {
        if (offline) throw Problem(0, "Нет связи с сервером.")
        grant.verify()
        val saved = grant.open()
        if (saved.sheet.templateName != "DND5") throw Problem(409, "Шаблон персонажа изменился.")
        if (saved.pending) throw Problem(409, "Сначала завершите сохранение в листе персонажа.")
        val library = if (focus is RosterStatusFocus.Effect) space.sheetLibraries.load(focus.character, saved.sheet) else null
        saved to library
    }
    val loaded = request.value
    if (loaded == null) {
        FormDialog(close, title = { ShareHeading("Состояние персонажа") },
            confirmButton = {
                if (request.failure != null) ShareButton(request::retry, enabled = !offline) { Text("Повторить") }
            },
            dismissButton = { ShareTextButton(close) { Text("Отмена") } },
            text = {
                val failure = request.failure
                if (failure != null) ShareHint(failure) else ShareSpinner()
            })
        return
    }
    val (saved, library) = loaded
    val title = when (focus) {
        is RosterStatusFocus.Effect -> library?.entries?.get(focus.effect)?.name ?: "Состояние №${focus.effect}"
        is RosterStatusFocus.Condition -> focus.kind.title(saved.sheet.sourceVersion)
    }
    val repo = grant.repository(saved.sheet)
    val action = rememberAction()
    var staged by remember(grant) { mutableStateOf<SavedSheet?>(null) }
    fun dismiss() { if (!action.busy) close() }
    suspend fun deliver() {
        val result = repo.flush(focus.character)
        if (result.pending) {
            staged = result
            throw Problem(409, result.draft.blocked ?: "Сохранение ещё не подтверждено.")
        }
        refresh()
        close()
    }
    val pending = staged
    if (pending != null) {
        FormDialog(::dismiss, title = { ShareHeading(title) },
            confirmButton = {
                if (pending.draft.blocked == null) ShareButton({ action.run { deliver() } },
                    enabled = !offline, busy = action.busy) { Text("Проверить отправку") }
            },
            dismissButton = {
                ShareTextButton(::dismiss, enabled = !action.busy) { Text("Закрыть") }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    when {
                        action.busy -> ShareHint("Сохраняем изменения.")
                        pending.rejected -> ShareHint(pending.draft.blocked.orEmpty())
                        pending.draft.blocked != null -> ShareHint("Состояние изменилось. Откройте его заново, чтобы увидеть актуальные значения.")
                        else -> {
                            Feedback(action)
                            ShareHint("Ответ сервера ещё не получен. Повтор проверит ту же правку.")
                        }
                    }
                }
            })
        return
    }

    val fresh = focus.matches(player["data"].objectValue()["values"].objectValue()) &&
        focus.matches(saved.sheet.values)
    val enabled = fresh && !offline && !action.busy
    val feedback: @Composable () -> Unit = {
        if (!fresh) ShareHint("Состояние изменилось. Откройте настройки заново.")
        Feedback(action)
    }
    fun apply(patches: suspend () -> List<SheetPatch>) {
        action.run {
            val queued = repo.edit(focus.character, saved, patches())
            try {
                deliver()
            } catch (failure: Exception) {
                failure.explanation()
                if (!revoked) staged = repo.cached(focus.character)?.takeIf { it.pending } ?: queued
                throw failure
            }
        }
    }
    when (focus) {
        is RosterStatusFocus.Effect -> {
            val definitions = requireNotNull(library)
            EffectEditor(title, focus.original, definitions.entries[focus.effect], saved.sheet.sourceVersionId,
                enabled, ::dismiss, actions = { feedback() }) { replacement ->
                apply { withContext(Dispatchers.Default) {
                    val change = saved.sheet.editEffect(focus.original, replacement, definitions.entries)
                    reconcileFeatures(saved.sheet, change, definitions.entries, definitions.metadata)
                } }
            }
        }
        is RosterStatusFocus.Condition ->
            DndConditionEditor(focus.kind,saved.sheet.sourceVersion,focus.original,enabled,::dismiss,feedback) { value ->
                apply { listOf(focus.kind.patch(value)) }
            }
    }
}
