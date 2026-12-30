package ru.dndshare.data

import kotlinx.coroutines.sync.*
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.CreationDraft
import ru.dndshare.client.model.*
import ru.dndshare.client.red.RedDraft

class UnavailableCharacterIcon internal constructor() :
    Problem(400, "Иконка персонажа недоступна. Выберите другую или уберите её из черновика.")

// The current Go endpoint uses BadRequestException for several unrelated validations.
// Match the known response only. Never display arbitrary server text as a prompt to remove data.
private fun creationIconProblem(response: Response): Problem? {
    if (response.status != 400) return null
    val error = runCatching { WireJson.parseToJsonElement(response.body).jsonObject }.getOrNull() ?: return null
    return if (error["type"] == JsonPrimitive("BadRequestException") &&
        error["desc"] == JsonPrimitive("Неизвестная иконка персонажа")) UnavailableCharacterIcon() else null
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class SavedSheet(
    val sheet: CharacterSheet, val draft: SheetDraft = SheetDraft(),
    // Keep old cached sheets byte-compatible with the compare-and-set store.
    @EncodeDefault(EncodeDefault.Mode.NEVER) val rejected: Boolean = false,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val lostSession: Boolean = false,
) {
    val displayed get() = SheetSnapshot(sheet, draft).displayed
    val pending get() = draft.edits.isNotEmpty()
}

data class CreatedCharacter(val uuid: String,val id: Long?)

class Characters internal constructor(
    private val http: Transport, private val local: LocalStore, private val account: Account,
    private val photos: Photos = Photos(null),
    private val grant: MasterSheet? = null,
    private val onQueued:()->Unit = {},
) {
    fun masterSheet(id: String, room: String) = MasterSheet(segment(id), segment(room), http, account, this)
    val masterSession get() = grant?.room
    private fun writable(id: String, sheet: CharacterSheet) =
        grant?.permits(id, sheet) ?: (sheet.userId == account.state.value.user?.id)

    private val lock = Mutex()
    private val queue = DocumentQueue(local, "pending")
    internal suspend fun hasIndexedDrafts()=queue.ids().isNotEmpty()

    suspend fun retryPending(except: String? = null) {
        if (account.state.value.offline) return
        queue.retry(except) { id ->
            val current = cached(id)
            if (current?.pending != true) {
                val raw = current?.let { WireJson.encodeToString(it) }
                queue.commit(id, LocalChange("sheet:$id", raw, raw), false)
            } else if (current.draft.blocked == null) flush(id)
        }
    }

    private fun path(id: String) = "/char/" + segment(id)

    /** Version reads use exactly the same access check as opening the character. */
    internal suspend fun sharedVersion(id:String):Long {
        require(masterSession==null)
        val version=http.json(path(id)+"/version")["version"]?.jsonPrimitive?.longOrNull
        return version?.takeIf { it>=0 } ?: throw Problem(502,"Не удалось проверить версию листа.")
    }

    private fun CharactersReply.ownedBy(id:Long):Boolean {
        if (chars.any { it.userId!=id }) return false
        val ids=chars.mapTo(mutableSetOf()) { it.uuid }
        return sessionsByChar.keys.all { it in ids }
    }

    suspend fun cachedList():CharactersReply? {
        val id=account.state.value.user?.id ?: return null
        return local.record<CharactersReply>("chars")?.takeIf { it.ownedBy(id) }
    }
    suspend fun list(): CharactersReply {
        val owner=account.state.value.user?.id ?: throw Problem(401,"Войдите в аккаунт.")
        val reply = http.get<CharactersReply>("/chars")
        if (!reply.ownedBy(owner)) throw Problem(403,"Список относится к другому аккаунту. Войдите заново.")
        local.cacheResponse("chars", reply)
        account.charactersChanged(reply.chars.isNotEmpty())
        return reply
    }

    suspend fun templates(): List<CharacterTemplate> {
        val result = try {
            http.json("/templates")
        } catch (failure: Problem) {
            if (failure.status == 0) local.record<List<CharacterTemplate>>("templates")?.let { return it }
            throw failure
        }
        return WireJson.decodeFromJsonElement<List<CharacterTemplate>>(result.getValue("templates"))
            .also { local.cacheResponse("templates", it) }
    }

    suspend fun prepareLogin(draft: CreationDraft): GuestWizard =
        prepareLogin(draft.editionId, draft.name, false, WireJson.encodeToString(draft))

    suspend fun prepareLogin(edition: Long, draft: RedDraft): GuestWizard =
        prepareLogin(edition, draft.name, true, WireJson.encodeToString(draft))

    private suspend fun prepareLogin(edition: Long, name: String, red: Boolean, document: String): GuestWizard {
        val state = account.state.value
        require(edition > 0 && state.user == null && !state.checking)
        val receipt = GuestWizard(edition, name, red, document, state.revision)
        val existing=local.read(receipt.key)
        if (existing==null) local.commit(receipt.key,null,document)
        else if (existing!=document) throw Problem(409,"Гостевой черновик изменился. Откройте его заново.")
        return receipt
    }

    private val wizardGate=Mutex()
    private suspend inline fun <reified T> checkpoint(key:String,empty:T) = wizardGate.withLock {
        val raw=local.read(key)
        WizardCheckpoint(local,wizardGate,key,raw,raw?.let { WireJson.decodeFromString<T>(it) } ?: empty,
            pending=local.read("$key:creation"),decode={ WireJson.decodeFromString<T>(it) }) {
            WireJson.encodeToString(it)
        }
    }

    suspend fun openWizard(empty:CreationDraft) = checkpoint("wizard:"+empty.editionId,empty)
    suspend fun openRedWizard(edition:Long) = checkpoint("red-wizard:$edition",RedDraft())

    suspend fun redDraft(edition: Long): RedDraft? = local.record("red-wizard:$edition")
    suspend fun draft(edition: Long): CreationDraft? = local.record("wizard:$edition")

    suspend fun saveDraft(draft: CreationDraft) = local.cache("wizard:" + draft.editionId, draft)
    internal suspend fun sendCreation(attempt:CreationAttempt): CreatedCharacter {
        val raw=http.call("/chars/creation/"+segment(attempt.action),"PUT",attempt.body,
            if ("iconImageUploadId" in attempt.body) ::creationIconProblem else null)
        val id = WireJson.parseToJsonElement(raw).jsonObject
        account.charactersChanged(true)
        return CreatedCharacter(segment(id.text("uuid")),id["charId"].referenceId())
    }

    internal suspend fun rememberSession(uuid: String, session: CharacterSession) {
        repeat(3) {
            val raw = local.read("chars") ?: return
            val cards = WireJson.decodeFromString<CharactersReply>(raw)
            if (cards.chars.none { it.uuid==uuid }) return
            val updated = cards.copy(sessionsByChar = cards.sessionsByChar + (uuid to listOf(session)))
            if (local.replace("chars",raw,WireJson.encodeToString(updated))) return
        }
    }

    suspend fun sessions(id: String): List<CharacterSession> =
        WireJson.decodeFromJsonElement(http.json(path(id) + "/sessions").getValue("sessions"))

    /** Check membership and connectivity before creating any server roll command. */
    suspend fun rollSession(id: String, preferred: String?): CharacterSession? = withTimeoutOrNull(3500) {
        try {
            sessions(id).selectedSession(preferred)
        } catch (problem: Problem) {
            if (problem.status != 0) throw problem
            null
        }
    }

    private suspend fun actionPending(id: String) = local.read("red-roll:$id") != null ||
        local.read("d20-roll:$id") != null || local.read("spell-action:$id") != null

    internal suspend fun synced(id: String): SavedSheet? {
        val saved = cached(segment(id))
        if (saved?.pending == true || actionPending(id))
            throw Problem(409, "Сначала дождитесь сохранения листа и завершения действий.")
        return saved
    }

    private suspend fun updateCard(id: String, fresh: CharacterSheet?) {
        val raw = local.read("chars") ?: return
        val list = WireJson.decodeFromString<CharactersReply>(raw)
        val rows = list.chars.mapNotNull { item ->
            when {
                item.uuid != id -> item
                fresh == null -> null
                else -> item.copy(data = fresh.data, version = fresh.version,
                    sourceVersion = fresh.sourceVersion, sourceVersionId = fresh.sourceVersionId,
                    publicVisible = fresh.publicVisible,iconImageUrl = fresh.iconImageUrl)
            }
        }
        val updated = list.copy(chars = rows,sessionsByChar = if (fresh == null) list.sessionsByChar - id else list.sessionsByChar)
        if (local.replace("chars",raw,WireJson.encodeToString(updated))) account.charactersChanged(rows.isNotEmpty())
    }

    suspend fun clone(id: String): String = lock.withLock {
        synced(id)
        val next = segment(http.json(path(id) + "/clone", "POST").text("uuid"))
        account.charactersChanged(true)
        next
    }

    suspend fun delete(row: Character) = lock.withLock {
        val id = segment(row.uuid)
        val owner = requireNotNull(account.state.value.user).id
        require(row.userId == owner && cachedList()?.chars?.any { it.uuid == id && it.userId == owner } == true)
        val saved = synced(id)
        http.call(path(id),"DELETE")
        queue.commit(id, LocalChange("sheet:$id", saved?.let { WireJson.encodeToString(it) }, null), false)
        local.forgetSheetExtras(id)
        updateCard(id,null)
    }

    suspend fun edition(id: String, before: SavedSheet, next: Edition): SavedSheet = lock.withLock {
        val sheet = before.sheet
        require(sheet.userId == account.state.value.user?.id && next.id > 0 && next.id != sheet.sourceVersionId)
        require(next.sourceId == 0L || next.sourceId == sheet.sourceId)
        if (synced(id) != before) throw Problem(409,"Лист изменился. Откройте его заново.")
        val result = http.json(path(id) + "/edition","PUT",buildJsonObject {
            put("version",sheet.version); put("sourceVersionId",next.id); put("confirmed",true)
        })
        val updated = WireJson.decodeFromJsonElement<CharacterSheet>(result)
        if (updated.userId != sheet.userId || updated.sourceId != sheet.sourceId || updated.sourceVersionId != next.id)
            throw Problem(502,"Не удалось подтвердить смену редакции. Обновите лист.")
        val saved = SavedSheet(updated)
        write(id,before,saved)
        updateCard(id,updated)
        saved
    }
    suspend fun icon(id: String, before: SavedSheet, png: ByteArray?): SavedSheet = lock.withLock {
        require(before.sheet.userId == account.state.value.user?.id && account.state.value.user != null)
        if (synced(id) != before || owned(id).version != before.sheet.version)
            throw Problem(409,"Лист изменился. Откройте его заново.")
        if (png == null) http.call(path(id) + "/icon-image", "DELETE")
        else photos.character(png,id)
        // The upload route only returns artwork. The server also increments the sheet version.
        val fresh = try { owned(id) } catch (e: Problem) {
            throw Problem(e.status,"Иконка изменена. Откройте лист заново, чтобы получить его новую версию.")
        }
        val updated = before.copy(sheet = fresh)
        write(id,before,updated)
        updateCard(id,fresh)
        updated
    }

    suspend fun visibility(id: String, visible: Boolean) {
        http.call(path(id) + "/public", "PUT", buildJsonObject { put("publicVisible", visible) })
    }

    suspend fun history(id: String, before: Long? = null): List<JsonObject> {
        require(before == null || before > 0)
        val owner = account.state.value.user?.id ?: throw Problem(401, "Войдите, чтобы просмотреть историю.")
        if (cached(id)?.sheet?.let { writable(id, it) } != true) throw Problem(403, "Нет доступа к истории листа.")
        val changes = http.sheetHistoryPage(id,before)
        if (account.state.value.user?.id != owner) throw Problem(403, "Аккаунт изменился.")
        return changes
    }
    suspend fun cached(id: String): SavedSheet? =
        local.record<SavedSheet>("sheet:$id")?.takeIf { writable(id,it.sheet) }

    suspend fun open(id: String): SavedSheet = lock.withLock {
        val key = "sheet:$id"
        val prev = local.read(key)
        val saved = prev?.let { WireJson.decodeFromString<SavedSheet>(it) }?.takeIf { writable(id,it.sheet) }
        if (saved?.pending == true) return@withLock saved
        val remote = try { http.get<CharacterSheet>(path(id)) } catch (e: Problem) {
            if ((e.status == 403 || e.status == 404) && local.replace(key, prev, null)) {
                local.forgetSheetExtras(id)
                updateCard(id,null)
            }
            throw e
        }
        val fetched = SavedSheet(remote, saved?.takeIf { it.sheet.userId==remote.userId }?.draft ?: SheetDraft())
        // A PATCH receipt and a later GET can order identical JSON keys differently.
        // Compose retains the equal cached model. Keep its representation for the
        // next byte-exact compare-and-set, including across simultaneous tabs.
        val fresh = saved?.takeIf { it == fetched } ?: fetched
        // Only owned sheets are available persistently. Guests and guests of a session retain no foreign copy.
        if (writable(id, remote)) local.commit(key, prev, WireJson.encodeToString(fresh))
        else if (prev!=null && local.replace(key,prev,null)) local.forgetSheetExtras(id)
        fresh
    }

    suspend fun edit(id: String, previous: SavedSheet, patches: List<SheetPatch>, metadata:List<JsonObject> = emptyList()): SavedSheet =
        change(id, previous) { doc, draft ->
            grant?.validate(metadata)
            val edit = createSheetEdit(doc, patches, metadata)
            val history = sheetHistoryStep(doc, patches)
            draft.copy(edits = draft.edits + edit, undo = (draft.undo + history).takeLast(50), redo = emptyList())
        }

    suspend fun undo(id: String, previous: SavedSheet, redo: Boolean): SavedSheet =
        change(id, previous) { doc, draft ->
            val step = (if (redo) draft.redo else draft.undo).last()
            draft.copy(
                edits = draft.edits + historyEdit(step, doc, redo),
                undo = if (redo) draft.undo + step else draft.undo.dropLast(1),
                redo = if (redo) draft.redo.dropLast(1) else draft.redo + step,
            )
        }

    private suspend fun change(id: String, previous: SavedSheet, amend: (JsonObject, SheetDraft) -> SheetDraft) =
        lock.withLock {
            require(writable(id, previous.sheet) && previous.draft.blocked == null)
            if (actionPending(segment(id)))
                throw Problem(409, "Сначала получите результат предыдущего действия.")
            val next = previous.copy(draft = amend(previous.displayed.data, previous.draft))
            write(id, previous, next)
            next
        }

    private suspend fun write(id: String, before: SavedSheet, after: SavedSheet) {
        queue.commit(id, LocalChange("sheet:$id", WireJson.encodeToString(before), WireJson.encodeToString(after)), after.pending,
            if (after.pending) sheetConditions(id) else emptyMap())
        if (after.pending && after.draft.blocked==null) onQueued()
    }

    private suspend fun owned(id: String): CharacterSheet {
        val key="sheet:$id"
        val previous=local.read(key)
        try {
            val fresh = http.get<CharacterSheet>(path(id))
            if (!writable(id, fresh)) throw Problem(403, "Владелец листа изменился.")
            return fresh
        } catch (error:Problem) {
            if (error.status==403 || error.status==404) {
                queue.commit(id,LocalChange(key,previous,null),false)
                local.forgetSheetExtras(id)
                updateCard(id,null)
            }
            throw error
        }
    }

    suspend fun review(id: String, displayed: SavedSheet): SheetReview = lock.withLock {
        require(displayed.draft.blocked != null)
        if (displayed != cached(id)) throw Problem(409, "Лист изменился в другом окне.")
        SheetReview.start(displayed, owned(id))
    }

    suspend fun resolve(id: String, review: SheetReview): SavedSheet = lock.withLock {
        require(review.finished)
        if (review.previous != cached(id)) throw Problem(409, "Лист изменился в другом окне. Обновите лист.")
        val latest = owned(id)
        if (review.remote != latest) throw SheetReviewChanged(SheetReview.start(review.previous, latest))
        // Old undo records refer to pre-conflict values and cannot be replayed over the new base.
        val next = SavedSheet(review.remote, SheetDraft(edits = review.kept))
        write(id, review.previous, next)
        next
    }

    suspend fun discardConflict(id: String, displayed: SavedSheet): SavedSheet = lock.withLock {
        val previous = requireNotNull(cached(id))
        require(previous.draft.blocked != null)
        if (displayed != previous) throw Problem(409, "Лист изменился в другом окне.")
        val fresh = SavedSheet(owned(id))
        write(id, previous, fresh)
        fresh
    }

    /** The immutable packet is persisted before I/O, including the original mutation id. */
    suspend fun flush(id: String): SavedSheet {
        if (grant != null) return drain(id)
        return account.sheetDeliveries.exclusive(account.state.value.revision, id) { drain(id) }
    }

    private suspend fun drain(id: String): SavedSheet = lock.withLock {
        var saved = requireNotNull(cached(id))
        require(writable(id, saved.sheet))
        var retries = 0
        while (saved.pending && saved.draft.blocked == null) {
            if (account.state.value.offline) throw Problem(0,"Нет связи с сервером.")
            val edit = saved.draft.edits.first()
            val packet = saved.draft.sending ?: SheetPacket(saved.sheet.version, edit.id, edit.patches, edit.metadata)
            if (saved.draft.sending == null) {
                val marked = saved.copy(draft = saved.draft.copy(sending = packet))
                write(id, saved, marked)
                saved = marked
            }
            val caller = currentCoroutineContext()
            caller.ensureActive()
            // Finish just this packet and its local acknowledgement across
            // screen disposal. Never continue the queue for a cancelled caller.
            suspend fun deliver(): SavedSheet {
                val next = try {
                    val receipt = http.submit(path(id) + "/data", packet)
                    acknowledge(saved, receipt)
                } catch (error: Problem) {
                    caller.ensureActive()
                    when (error.status) {
                        403,404 -> {
                            if (grant != null) throw error
                            // A rejected write alone is not proof that read access was revoked.
                            owned(id)
                            val room = edit.chronicleSession() ?: throw error
                            if (sessions(id).any { it.uuid == room }) throw error
                            saved.copy(rejected = true, lostSession = true, draft = saved.draft.copy(
                                sending = null,
                                blocked = "Персонаж больше не в сессии. Правка сохранена на устройстве. Сравните её с листом.",
                            ))
                        }
                        409 -> {
                            if (retries++ >= 2) throw error
                            rebase(saved, owned(id))
                        }
                        400, 413, 422 -> saved.copy(rejected = true, draft = saved.draft.copy(
                            sending = null,
                            blocked = "Сервер отклонил правку. Сравните её с листом и выберите, какие изменения сохранить.",
                        ))
                        else -> throw error
                    }
                }
                write(id, saved, next)
                return next
            }
            saved = if (grant == null) withContext(NonCancellable) { deliver() } else deliver()
            caller.ensureActive()
        }
        saved
    }

    /** A receipt can contain server normalization. Never replay a later write blindly over that change. */
    private fun acknowledge(saved: SavedSheet, receipt: SheetChange): SavedSheet {
        val updated = saved.sheet.copy(
            data = applySheetPatches(saved.sheet.data, receipt.patches), version = receipt.version,
        )
        val rest = saved.draft.copy(edits = saved.draft.edits.drop(1), sending = null)
        if (rest.edits.isEmpty()) return SavedSheet(updated, rest)
        val expected = applySheetPatches(saved.sheet.data, saved.draft.edits.first().patches)
        if (expected == updated.data) return SavedSheet(updated, rest)
        // The optimistic base can still display all unsent operations, including
        // changes to nodes the server has removed. Review fetches the latest base.
        return rebase(SavedSheet(updated.copy(data = expected), rest), updated)
    }

    private fun rebase(saved: SavedSheet, remote: CharacterSheet): SavedSheet {
        var cursor = remote.data
        val remaining = mutableListOf<SheetEdit>()
        for (edit in saved.draft.edits) {
            val updated = runCatching {
                val moved = requireNotNull(rebaseSheetEdit(edit, cursor))
                cursor = applySheetPatches(cursor, moved.patches)
                moved
            }.getOrNull() ?: return saved.copy(draft = saved.draft.copy(
                blocked = if (grant != null) "Игрок изменил те же поля. Ваш вариант доступен только пока лист открыт."
                    else "Эти же поля изменены на другом устройстве. Ваши правки сохранены локально.",
            ))
            if (updated.patches.isNotEmpty() || updated.metadata.isNotEmpty()) remaining.add(updated)
        }
        return SavedSheet(remote, saved.draft.copy(edits = remaining, sending = null))
    }
}

/** Only an unbound sheet may default to the first campaign. */
fun List<CharacterSession>.selectedSession(preferred: String?): CharacterSession? =
    if (preferred.isNullOrBlank()) firstOrNull() else firstOrNull { it.uuid == preferred }
