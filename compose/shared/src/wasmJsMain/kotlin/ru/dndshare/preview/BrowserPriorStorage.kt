@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package ru.dndshare.preview

import kotlinx.coroutines.await
import kotlin.js.*
import ru.dndshare.client.model.WireJson
import ru.dndshare.data.*

@JsFun("""async raw => {
    const prefixes=JSON.parse(raw)
    const locks=await navigator.locks?.query?.()
    const active=new Set((locks?.held||[]).map(row=>'journal:'+row.name))
    return await new Promise((resolve,reject)=>{
        const open=indexedDB.open('dndshare-local',1)
        let missing=false
        open.onupgradeneeded=()=>{missing=true;open.transaction.abort()}
        open.onerror=()=>missing?resolve('[]'):reject(open.error)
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
                const cursor=store.openCursor(IDBKeyRange.bound(prefix,prefix+String.fromCharCode(65535)))
                cursor.onsuccess=()=>{
                    const row=cursor.result
                    if(!row)return
                    if(active.has(row.key)){failed='active';tx.abort();return}
                    const value=typeof row.value==='string'?row.value:JSON.stringify(row.value)
                    const length=encoder.encode(value).length
                    bytes+=length
                    if(length>12*1024*1024 || bytes>32*1024*1024 || rows.length>=100){
                        failed='limit';tx.abort();return
                    }
                    rows.push({key:row.key,value})
                    row.continue()
                }
            }
            tx.oncomplete=()=>{db.close();resolve(JSON.stringify(rows))}
            tx.onabort=()=>{db.close();if(failed)resolve(failed);else reject(tx.error)}
        }
    })
}""")
private external fun priorRecords(raw: String): Promise<JsString>

internal object BrowserPriorStorage : PriorStorage {
    override suspend fun read(account: Long): List<PriorRecord> {
        val raw = priorRecords(WireJson.encodeToString(priorPrefixes(account))).await<JsString>().toString()
        return when (raw) {
            "active" -> throw Problem(409,"Закройте редактор старого клиента и повторите проверку.")
            "limit" -> throw Problem(413,"Очередь слишком большая для переноса за один раз.")
            else -> WireJson.decodeFromString<List<PriorRecord>>(raw)
        }
    }
}
