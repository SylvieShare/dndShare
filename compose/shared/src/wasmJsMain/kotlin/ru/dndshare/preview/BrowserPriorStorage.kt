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
    const prefixes=JSON.parse(raw)
    const locks=exact?null:await navigator.locks?.query?.()
    const active=new Set((locks?.held||[]).map(row=>'journal:'+row.name))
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
            let bytes=0, failed=''
            const encoder=new TextEncoder()
            for(const prefix of prefixes){
                const cursor=store.openCursor(exact?IDBKeyRange.only(prefix):IDBKeyRange.bound(prefix,prefix+String.fromCharCode(65535)))
                cursor.onsuccess=()=>{
                    const row=cursor.result
                    if(!row)return
                    const value=typeof row.value==='string'?row.value:JSON.stringify(row.value)
                    const length=encoder.encode(value).length
                    bytes+=length
                    if(length>12*1024*1024 || bytes>32*1024*1024 || rows.length>=100){
                        failed='limit';tx.abort();return
                    }
                    rows.push({key:row.key,value,active:active.has(row.key)})
                    row.continue()
                }
            }
            tx.oncomplete=()=>{db.close();resolve(rows)}
            tx.onabort=()=>{db.close();if(failed)resolve(failed);else reject(tx.error)}
        }
    })
    if(typeof result==='string')return result
    const encoder=new TextEncoder()
    for(const row of result){
        const bytes=await crypto.subtle.digest('SHA-256',encoder.encode(row.value))
        row.fingerprint=Array.from(new Uint8Array(bytes),b=>b.toString(16).padStart(2,'0')).join('')
    }
    return JSON.stringify(result)
}""")
private external fun priorRecords(raw: String, exact: Boolean): Promise<JsString>

// Vue localStorage keys have no owner suffix. Resolve the previous profile locally before
// reading the draft. An anonymous draft is only offered in the guest workspace.
@JsFun("""async (owner,key,limit) => {
    if(!(key in localStorage))return ''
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
    if(profile===null ? owner!=='' :
        (!owner || !profile.payload?.auth || String(profile.payload.user?.id)!==owner ||
          !(profile.expiresAt>Date.now())))return ''
    const raw=localStorage.getItem(key)
    if(!raw)return ''
    const bytes=new TextEncoder().encode(raw)
    if(bytes.length>limit)return 'limit'
    const digest=await crypto.subtle.digest('SHA-256',bytes)
    return JSON.stringify({key,value:raw,fingerprint:Array.from(new Uint8Array(digest),n=>n.toString(16).padStart(2,'0')).join('')})
}""")
private external fun localRecord(owner:String,key:String,limit:Int):Promise<JsString>

internal object BrowserPriorStorage : PriorStorage, PriorWizardStorage, PriorSheetStorage {
    override suspend fun wizard(owner:Long?,kind:PriorWizardKind)=readLocal(owner,kind.storageKey,2)
    override suspend fun snapshots(owner:Long,id:String):PriorRecord? {
        require(owner>0 && id.matches(Regex("[a-zA-Z0-9_-]{1,128}")))
        return readLocal(owner,"dndshare.characterSnapshots.v1.$id",8)
    }
    private suspend fun readLocal(owner:Long?,key:String,limitMb:Int):PriorRecord? {
        val raw=localRecord(owner?.toString().orEmpty(),key,limitMb*1024*1024).await<JsString>().toString()
        return when(raw) {
            "" -> null
            "limit" -> throw Problem(413,"Запись слишком большая. Она осталась в прежнем клиенте.")
            else -> WireJson.decodeFromString<PriorRecord>(raw)
        }
    }

    override suspend fun reserve(key: String): () -> Unit {
        require(key.startsWith(priorPrefix))
        val handle = reserveRecord(key.removePrefix("journal:"))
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
        require(priorPrefixes(account).any { key.startsWith(it) })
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
