package ru.dndshare.data

import ru.dndshare.client.model.WireJson
import ru.dndshare.client.model.text
import kotlinx.serialization.json.jsonObject
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One editor owns the exact revision it read. All writes and reopenings in this workspace
 * share a FIFO lock, including the last keystroke when the editor leaves composition. */
class WizardCheckpoint<T> internal constructor(
    private val store:LocalStore, private val gate:Mutex, private val key:String,
    private var expected:String?, val initial:T, pending:String?, private val decode:(String)->T, private val encode:(T)->String,
) {
    private var closed=false
    private val submission=WizardSubmission(store,key,pending)
    val pendingCreation get()=submission.pending
    val hasSavedDraft get()=expected!=null
    private val stale=MutableStateFlow(false)
    val changedElsewhere=stale.asStateFlow()

    private fun rejectStale():Nothing {
        stale.value=true
        throw Problem(409,"Черновик изменился в другом окне. Откройте сохранённую версию.")
    }
    private fun shelfKey(kind:PriorWizardKind,slot:String=key)="wizard-alternate:${kind.storageKey}:$slot"

    suspend fun offers(
        storage:PriorWizards,kind:PriorWizardKind,editions:Map<String,Long> = emptyMap(),
        convert:(String)->T?,
    ):WizardOffers<T> {
        val raw=store.read(shelfKey(kind))
        val shelf=raw?.let { WireJson.decodeFromString<WizardShelf>(it) }
        val saved=shelf?.backups.orEmpty().map { WizardOffer(decode(it),it,raw,null,kind,this) }
        // A missing or unreadable legacy store must not hide this owner's local alternatives.
        var unclaimed:String?=null
        val incoming=try { incoming(storage,kind,editions,convert,raw,shelf) { unclaimed=it } }
        catch (failure:Exception) {
            failure.explanation()
            return WizardOffers(saved,true)
        }
        return WizardOffers(listOfNotNull(incoming)+saved,false,unclaimed)
    }

    private suspend fun incoming(
        storage:PriorWizards,kind:PriorWizardKind,editions:Map<String,Long>,convert:(String)->T?,
        raw:String?,shelf:WizardShelf?,unclaimed:(String)->Unit,
    ):WizardOffer<T>? {
        val record=storage.read(kind) ?: return null
        if (record.fingerprint==shelf?.imported) return null
        // Vue also accepted guest edits after its local identity expired.
        // Do not decode fields, names or edition until ownership is confirmed.
        if (!storage.approved(kind,record)) {
            unclaimed(record.fingerprint)
            return null
        }
        if (editions.isNotEmpty()) {
            val version=WireJson.parseToJsonElement(record.value).jsonObject.text("version").ifBlank { "2014" }
            val target=editions[version]?.let { "wizard:$it" }
            if (target!=null && target!=key &&
                store.record<WizardShelf>(shelfKey(kind,target))?.imported==record.fingerprint) return null
        }
        val draft=convert(record.value) ?: return null
        return WizardOffer(draft,null,raw,record,kind,this)
    }

    /** Keep the displaced draft under the same account and edition. The old site's
     * copy is read-only and both local slots must still be exactly as reviewed. */
    suspend fun accept(storage:PriorWizards,offer:WizardOffer<T>,current:T):T = gate.withLock {
        if (stale.value) rejectStale()
        val conflict="Черновик изменился. Откройте создание персонажа заново."
        if (closed || offer.checkpoint!==this || (expected?.let(decode) ?: initial)!=current)
            throw Problem(409,conflict)
        val record=offer.source
        if (record!=null && storage.read(offer.kind)!=record) throw Problem(409,conflict)
        val old=offer.oldShelf?.let { WireJson.decodeFromString<WizardShelf>(it) }
        val imported=record?.fingerprint ?: requireNotNull(old).imported
        val next=encode(offer.value)
        val remaining=(listOfNotNull(expected)+old?.backups.orEmpty())
            .filterNot { it==offer.backup || it==next }.distinct()
        val shelf=WireJson.encodeToString(WizardShelf(imported,remaining.firstOrNull(),remaining.drop(1)))
        if (!store.replacePair(LocalChange(key,expected,next),LocalChange(shelfKey(offer.kind),offer.oldShelf,shelf),
                mapOf("$key:creation" to null))) {
            if (store.read(key)!=expected) rejectStale()
            throw Problem(409,conflict)
        }
        expected=next
        offer.value
    }

    suspend fun save(value:T) = withContext(NonCancellable) {
        gate.withLock {
            if (closed) return@withLock
            // Once rejected, this editor cannot overwrite a later deletion or recreation.
            if (stale.value) rejectStale()
            val next=encode(value)
            if (next!=expected) {
                if (!store.replace(key,expected,next)) rejectStale()
                expected=next
            } else if (store.read(key)!=expected) rejectStale()
        }
    }

    suspend fun create(
        characters:Characters, submitted:T, template:Long, edition:Long, document:kotlinx.serialization.json.JsonObject,
        icon:Long?=null, invitation:Invitation?=null,
    ):CreatedCharacter {
        val attempt=gate.withLock {
            if (closed || stale.value || expected!=encode(submitted)) rejectStale()
            submission.reserve(requireNotNull(expected),template,edition,document,icon,invitation) ?: rejectStale()
        }
        return send(characters,attempt)
    }

    suspend fun retryCreation(characters:Characters,attempt:CreationAttempt):CreatedCharacter {
        gate.withLock {
            if (closed || stale.value || !submission.current(attempt)) rejectStale()
        }
        return send(characters,attempt)
    }

    suspend fun forgetCreation(attempt:CreationAttempt)=gate.withLock {
        if (!submission.release(attempt)) rejectStale()
    }

    private suspend fun send(characters:Characters,attempt:CreationAttempt):CreatedCharacter {
        val result=try {
            characters.sendCreation(attempt)
        } catch (failure:Problem) {
            // Validation failed before the insert. An ambiguous timeout, lost session,
            // rollback or conflict must retain the exact request for an explicit retry.
            if (failure.status in setOf(400,413,422)) gate.withLock { submission.release(attempt) }
            throw failure
        }
        withContext(NonCancellable) {
            gate.withLock {
                submission.finish(attempt)
                closed=true
            }
        }
        return result
    }
}
