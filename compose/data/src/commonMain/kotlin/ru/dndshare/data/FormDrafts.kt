package ru.dndshare.data

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.uuid.Uuid
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.model.WireJson

internal fun personalDraftPrefix(character:String)="form:personal:"+segment(character)+":"

/** Never send form drafts in the document outbox. They have not been confirmed. */
class FormDrafts internal constructor(private val local:LocalStore,private val userId:Long?=null) {
    /** Never persist a master's or visitor's copy of another player's text. */
    fun personal(character:String,owner:Long,field:String):FormDraft? {
        if (owner<=0 || owner!=userId) return null
        return FormDraft(local,personalDraftPrefix(character)+segment(field))
    }

    private val worldLock=Mutex()
    private val epochs=kotlinx.coroutines.flow.MutableStateFlow(emptyMap<String,Int>())
    /** Active screens compare their permission snapshot with this generation. */
    val worldEpochs:kotlinx.coroutines.flow.StateFlow<Map<String,Int>> get()=epochs

    fun item(edition:Long,type:Long,id:Long?,privileged:Boolean=false) =
        entry("item",edition,type,id,privileged)
    fun word(source:Long,type:Long,id:Long?,privileged:Boolean=false) =
        entry("word",source,type,id,privileged)

    private fun entry(kind:String,source:Long,type:Long,id:Long?,privileged:Boolean):FormDraft {
        val scope=if (privileged) "admin:" else ""
        return FormDraft(local,"form:$scope$kind:$source:$type:"+(id?.toString() ?: "new"))
    }
    fun world(session:String,kind:StoryKind,id:Long?,parent:Long?=null,field:String="form"):FormDraft {
        require(kind in worldKinds)
        val record=id?.toString() ?: "new-"+(parent ?: 0)
        val epoch=epochs.value[session]
        return FormDraft(local,"form:world:"+segment(session)+":"+kind.endpoint+":"+record+":"+segment(field),
            worldLock) { epochs.value[session]==epoch }
    }
    suspend fun forgetWorld(session:String) = worldLock.withLock {
        epochs.value=epochs.value+(session to ((epochs.value[session] ?: 0)+1))
        local.clear("form:world:"+segment(session)+":")
    }
}

@Serializable
private data class StoredForm(val base:JsonObject,val fields:JsonObject,val creationId:String?=null)

class FormDraft internal constructor(private val store:LocalStore,private val key:String,
    private val lock:Mutex=Mutex(),private val allowed:()->Boolean={true}) {
    private var expected:String?=null
    private var base:JsonObject?=null
    private var finished=false
    private var creationId:Uuid?=null

    /** Inspect a field for a draft badge without claiming, restoring or deleting it. */
    suspend fun hasChanges(original:JsonObject):Boolean=lock.withLock {
        if (!allowed()) return@withLock false
        val raw=store.read(key) ?: return@withLock false
        val saved=WireJson.decodeFromString<StoredForm>(raw)
        saved.fields!=original || saved.creationId!=null
    }

    suspend fun open(original:JsonObject):JsonObject? = lock.withLock {
        if (!allowed()) throw Problem(403,"Доступ к черновику отозван.")
        val raw=store.read(key)
        expected=raw
        base=original
        val saved=raw?.let { WireJson.decodeFromString<StoredForm>(it) } ?: return@withLock null
        creationId=saved.creationId?.let { Uuid.parse(it) }
        if (saved.fields==original && creationId==null) {
            store.replace(key,raw,null)
            expected=null
            return@withLock null
        }
        if (saved.base!=original) throw EditConflict(saved.fields,original)
        saved.fields
    }

    fun checkRemote(fields:JsonObject,remote:JsonObject) {
        if (remote!=base) throw EditConflict(fields,remote)
    }

    suspend fun save(fields:JsonObject) = lock.withLock {
        if (finished || !allowed()) return@withLock
        persist(fields)
    }

    /** Persist the request identity before sending. A retry in another tab must still
     * own this exact draft, even when its visible fields have not changed. */
    internal suspend fun prepareCreation(fields:JsonObject):Uuid=lock.withLock {
        check(!finished && allowed())
        if (store.read(key)!=expected) throw Problem(409,"Черновик изменён в другом окне. Откройте его заново.")
        val id=creationId ?: Uuid.random()
        creationId=id
        persist(fields)
        id
    }

    /** Explicitly resume an old form against the version the owner just reviewed.
     * Seal this handle so a late observation cannot rewrite the rebased form. */
    suspend fun rebase(original:JsonObject,fields:JsonObject) = lock.withLock {
        check(base!=null && creationId==null && !finished && allowed())
        if (store.read(key)!=expected) throw Problem(409,"Черновик изменён в другом окне. Откройте его заново.")
        persist(fields,original)
        finished=true
    }

    private suspend fun persist(fields:JsonObject,original:JsonObject=requireNotNull(base)) {
        val next=if (fields==original && creationId==null) null else
            WireJson.encodeToString(StoredForm(original,fields,creationId?.toString()))
        if (next==expected) return
        withContext(NonCancellable) {
            store.commit(key,expected,next)
            expected=next
        }
    }

    // A newer draft in another window must survive completion of this form.
    suspend fun finish() = lock.withLock {
        finished=true
        if (allowed()) expected?.let { store.replace(key,it,null) }
    }
}
