@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package ru.dndshare.preview

import kotlinx.coroutines.await
import kotlin.js.*
import ru.dndshare.client.model.WireJson
import ru.dndshare.data.*

// The handle exists before the first suspension. A cancellation while the browser is
// granting a lock still resolves its hold promise, so closing the dialog cannot strand it.
@JsFun("""name => {
    let release
    const hold=new Promise(resolve=>{ release=resolve })
    const ready=new Promise((resolve,reject)=>{
        if(!navigator.locks?.request){resolve('unavailable');return}
        navigator.locks.request(name,{ifAvailable:true},lock=>{
            resolve(lock?'held':'busy')
            if(lock)return hold
        }).catch(reject)
    })
    return {ready,release}
}""")
private external fun reserveRecord(name: String): JsAny

@JsFun("handle => handle.ready")
private external fun ready(handle: JsAny): Promise<JsString>

@JsFun("handle => handle.release()")
private external fun release(handle: JsAny)

@JsFun("""async (raw,exact) => {
    const requested=JSON.parse(raw)
    const prefixes=requested.map(key=>key.replace(/^local:/,'journal:'))
    const locks=exact?null:await navigator.locks?.query?.()
    const active=new Set((locks?.held||[]).map(row=>'journal:'+row.name))
    const encoder=new TextEncoder()
    let bytes=0
    const fits=(value,count)=>{
        const length=encoder.encode(value).length
        bytes+=length
        return length<=12*1024*1024 && bytes<=32*1024*1024 && count<100
    }
    const result=await new Promise((resolve,reject)=>{
        const open=indexedDB.open('dndshare-local',1)
        let missing=false
        open.onupgradeneeded=()=>{missing=true;open.transaction.abort()}
        open.onerror=()=>missing?resolve([]):reject(open.error)
        open.onblocked=()=>reject(Error('blocked'))
        open.onsuccess=()=>{
            const db=open.result
            if(!db.objectStoreNames.contains('records')) {db.close();reject(Error('schema'));return}
            const tx=db.transaction('records','readonly')
            const store=tx.objectStore('records')
            const rows=[]
            let failed=''
            for(const prefix of prefixes){
                const cursor=store.openCursor(exact?IDBKeyRange.only(prefix):IDBKeyRange.bound(prefix,prefix+String.fromCharCode(65535)))
                cursor.onsuccess=()=>{
                    const row=cursor.result
                    if(!row)return
                    const value=typeof row.value==='string'?row.value:JSON.stringify(row.value)
                    if(!fits(value,rows.length)){
                        failed='limit';tx.abort();return
                    }
                    const red=/^account:([0-9]+):red-roll:([a-f0-9-]+)$/.exec(row.key)
                    const lock=red?'journal:dndshare.document-pending.v1.character:'+red[1]+':'+red[2]:row.key
                    rows.push({key:row.key,value,active:active.has(lock)})
                    row.continue()
                }
            }
            tx.oncomplete=()=>{db.close();resolve(rows)}
            tx.onabort=()=>{db.close();if(failed)resolve(failed);else reject(tx.error)}
        }
    })
    if(typeof result==='string')return result
    // Same editor lock, separate receipts. Never read a different account's values.
    if(!exact || requested[0].startsWith('local:')){
        const journal=new Map(result.map(row=>[row.key,row.value]))
        const localKeys=exact?[prefixes[0].slice(8)]:Object.keys(localStorage)
        for(const name of localKeys){
            const key='journal:'+name
            if(!prefixes.some(prefix=>key.startsWith(prefix)))continue
            const value=localStorage.getItem(name)
            if(value===null || journal.get(key)===value)continue
            if(!fits(value,result.length))return 'limit'
            result.push({key:'local:'+name,value,active:active.has(key)})
        }
    }
    const selected=exact?result.filter(row=>row.key===requested[0]):result
    for(const row of selected){
        const bytes=await crypto.subtle.digest('SHA-256',encoder.encode(row.value))
        row.fingerprint=Array.from(new Uint8Array(bytes),b=>b.toString(16).padStart(2,'0')).join('')
    }
    return JSON.stringify(selected)
}""")
private external fun priorRecords(raw: String, exact: Boolean): Promise<JsString>

// Vue localStorage keys have no owner suffix. Resolve the previous profile locally before
// reading the draft. An anonymous draft is only offered in the guest workspace.
@JsFun("""async (owner,key,limit,confirmed) => {
    const raw=localStorage.getItem(key)
    if(!raw)return ''
    const profile=await new Promise((resolve,reject)=>{
        const open=indexedDB.open('dndshare-local',1)
        let missing=false
        open.onupgradeneeded=()=>{missing=true;open.transaction.abort()}
        open.onerror=()=>missing?resolve(null):reject(open.error)
        open.onblocked=()=>reject(Error('blocked'))
        open.onsuccess=()=>{
            const db=open.result
            if(!db.objectStoreNames.contains('records')){db.close();reject(Error('schema'));return}
            const tx=db.transaction('records','readonly')
            const identity=tx.objectStore('records').get('identity')
            tx.oncomplete=()=>{db.close();resolve(identity.result??null)}
            tx.onabort=()=>{db.close();reject(tx.error)}
        }
    })
    const expired=profile!==null && !(profile.expiresAt>Date.now())
    if(profile===null ? owner!=='' :
        (!owner || !profile.payload?.auth || String(profile.payload.user?.id)!==owner ||
          !Number.isSafeInteger(profile.expiresAt) || profile.expiresAt<=0 || (expired && !confirmed)))return ''
    if(localStorage.getItem(key)!==raw)throw Error('changed')
    const bytes=new TextEncoder().encode(raw)
    if(bytes.length>limit)return 'limit'
    const digest=await crypto.subtle.digest('SHA-256',bytes)
    return JSON.stringify({key,value:raw,unclaimed:expired,fingerprint:Array.from(new Uint8Array(digest),n=>n.toString(16).padStart(2,'0')).join('')})
}""")
private external fun localRecord(owner:String,key:String,limit:Int,confirmed:Boolean):Promise<JsString>

@JsFun("""key => {try{return localStorage.getItem(key)}catch{return null}}""")
private external fun preference(key:String):String?

internal object BrowserPriorStorage : PriorMigrationSource, PriorSheetStorage, PriorPreferenceStorage, PriorSessionStorage {
    override suspend fun preference(owner:Long,session:String,field:SessionPreference):String? {
        require(owner>0 && session.matches(Regex("[a-zA-Z0-9_-]{1,128}")))
        val key=when(field) {
            SessionPreference.Arc -> "chapter-graph:last-arc:$session"
            SessionPreference.Workspace -> "session-workspace:v1:$session"
            else -> "dnd-share:session-${field.suffix}:v1:$session"
        }
        return readLocal(owner,key,1)?.value
    }
    override suspend fun camera(owner:Long,session:String,kind:StoryKind,parent:Long):String? {
        require(owner>0 && session.matches(Regex("[a-zA-Z0-9_-]{1,128}")) && kind.level.isNotBlank() && parent>0)
        return readLocal(owner,"nested-graph:view:${kind.level}:$session:$parent",1)?.value
    }
    override val preferences by lazy {
        PriorPreferences.read(preference("dndshare.gameContext.sourceVersionId"),
            preference("dndshare.handbook.contentSourceIds")).copy(forceLod=preference("dndshare.maps.force-lod")=="true")
    }

    override suspend fun wizard(owner:Long?,kind:PriorWizardKind)=readLocal(owner,kind.storageKey,2)

    override suspend fun confirmedWizard(owner:Long,kind:PriorWizardKind):PriorRecord? {
        require(owner>0)
        return readLocal(owner,kind.storageKey,2,confirmed=true)
    }

    override suspend fun snapshots(owner:Long,id:String):PriorRecord? {
        require(owner>0 && id.matches(Regex("[a-zA-Z0-9_-]{1,128}")))
        return readLocal(owner,"dndshare.characterSnapshots.v1.$id",8)
    }
    private suspend fun readLocal(owner:Long?,key:String,limitMb:Int,confirmed:Boolean=false):PriorRecord? {
        val raw=localRecord(owner?.toString().orEmpty(),key,limitMb*1024*1024,confirmed).await<JsString>().toString()
        return when(raw) {
            "" -> null
            "limit" -> throw Problem(413,"Запись слишком большая. Она осталась в прежнем клиенте.")
            else -> WireJson.decodeFromString<PriorRecord>(raw)
        }
    }

    override suspend fun reserve(key: String): () -> Unit {
        val journal = priorJournalKey(key)
        val lock = if (journal.startsWith("account:")) {
            val owner = requireNotNull(journal.substringAfter(':').substringBefore(':').toLongOrNull())
            require(priorPrefixes(owner).any { journal.startsWith(it) })
            priorPrefix.removePrefix("journal:") + "character:$owner:" + journal.substringAfter(":red-roll:")
        } else {
            require(journal.startsWith(priorPrefix))
            journal.removePrefix("journal:")
        }
        val handle = reserveRecord(lock)
        try {
            if (ready(handle).await<JsString>().toString()=="busy")
                throw Problem(409,priorEditorMessage)
            return { release(handle) }
        } catch (failure: Throwable) {
            release(handle)
            throw failure
        }
    }

    override suspend fun read(account: Long) = rows(priorPrefixes(account),false)

    override suspend fun selected(account: Long, key: String): PriorRecord? {
        require(priorPrefixes(account).any { priorJournalKey(key).startsWith(it) })
        return rows(listOf(key),true).singleOrNull()
    }

    private suspend fun rows(keys: List<String>,exact: Boolean): List<PriorRecord> {
        val raw = priorRecords(WireJson.encodeToString(keys),exact).await<JsString>().toString()
        return when (raw) {
            "limit" -> throw Problem(413,"Очередь слишком большая для переноса за один раз.")
            else -> WireJson.decodeFromString<List<PriorRecord>>(raw)
        }
    }
}
