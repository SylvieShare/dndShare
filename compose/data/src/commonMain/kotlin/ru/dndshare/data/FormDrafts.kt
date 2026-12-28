package ru.dndshare.data

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.model.WireJson

/** Never send form drafts in the document outbox. They have not been confirmed. */
class FormDrafts internal constructor(private val local:LocalStore) {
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
private data class StoredForm(val base:JsonObject,val fields:JsonObject)

class FormDraft internal constructor(private val store:LocalStore,private val key:String,
    private val lock:Mutex=Mutex(),private val allowed:()->Boolean={true}) {
    private var expected:String?=null
    private var base:JsonObject?=null
    private var finished=false

    suspend fun open(original:JsonObject):JsonObject? = lock.withLock {
        if (!allowed()) throw Problem(403,"Доступ к черновику отозван.")
        val raw=store.read(key)
        expected=raw
        base=original
        val saved=raw?.let { WireJson.decodeFromString<StoredForm>(it) } ?: return@withLock null
        if (saved.fields==original) {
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
        val original=requireNotNull(base)
        val next=if (fields==original) null else WireJson.encodeToString(StoredForm(original,fields))
        if (next==expected) return@withLock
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
