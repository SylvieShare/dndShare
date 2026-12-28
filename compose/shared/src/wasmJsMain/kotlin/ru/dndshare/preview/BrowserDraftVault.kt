@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)
package ru.dndshare.preview

import kotlin.js.Promise

// A non-exportable key stays outside the workspace store. Serialize key creation
// with an IndexedDB transaction so two tabs can never replace each other's key.
@JsFun("""async (label,text,open) => {
    const db=await new Promise((resolve,reject)=>{
        const req=indexedDB.open('dndshare-compose-draft-keys',1)
        req.onupgradeneeded=()=>req.result.createObjectStore('keys')
        req.onerror=()=>reject(req.error)
        req.onsuccess=()=>resolve(req.result)
    })
    let key
    try {
        const candidate=open?null:await crypto.subtle.generateKey({name:'AES-GCM',length:256},false,['encrypt','decrypt'])
        await new Promise((resolve,reject)=>{
            const tx=db.transaction('keys',open?'readonly':'readwrite')
            const store=tx.objectStore('keys')
            const get=store.get('v1')
            get.onsuccess=()=>{
                key=get.result
                if(!key && candidate){key=candidate;store.add(key,'v1')}
            }
            tx.onabort=()=>reject(tx.error)
            tx.oncomplete=()=>resolve()
        })
    } finally {db.close()}
    if(!key)throw Error('Missing local draft key')
    const encoder=new TextEncoder()
    const additionalData=encoder.encode(label)
    if(open){
        const bytes=Uint8Array.from(atob(text),c=>c.charCodeAt(0))
        const plain=await crypto.subtle.decrypt({name:'AES-GCM',iv:bytes.slice(0,12),additionalData},key,bytes.slice(12))
        return new TextDecoder().decode(plain)
    }
    const iv=crypto.getRandomValues(new Uint8Array(12))
    const result=new Uint8Array(await crypto.subtle.encrypt({name:'AES-GCM',iv,additionalData},key,encoder.encode(text)))
    let raw=String.fromCharCode(...iv)
    for(let i=0;i<result.length;i+=16384)raw+=String.fromCharCode(...result.subarray(i,i+16384))
    return btoa(raw)
}""")
internal external fun protectDraft(label:String,data:String,open:Boolean):Promise<JsString>
