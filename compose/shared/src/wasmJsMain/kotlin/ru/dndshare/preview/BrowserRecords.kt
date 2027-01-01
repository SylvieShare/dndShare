@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)
package ru.dndshare.preview

import kotlin.js.Promise

// Per-document connection. A transaction still reads its own profile, values
// and guards. Neither private records nor transaction results are memoized.
@JsFun("""() => {
    let current = null
    function connect() {
        if (current) return current
        const ready = new Promise((resolve,reject) => {
            const open = indexedDB.open('dndshare-compose',1)
            open.onerror = () => reject(open.error)
            open.onupgradeneeded = () => open.result.createObjectStore('records')
            open.onsuccess = () => {
                const db = open.result
                db.onversionchange = () => {
                    if (current === ready) current = null
                    db.close()
                }
                db.onclose = () => { if (current === ready) current = null }
                resolve(db)
            }
        })
        current = ready
        ready.catch(() => { if (current === ready) current = null })
        return ready
    }
    window.addEventListener('pagehide', () => {
        const previous = current
        current = null
        // Previously submitted transactions are allowed to finish, including
        // those waiting for the first open when the page was hidden.
        if (previous) previous.then(db => db.close(), () => {})
    })
    return (op,key,expected,value,other,prior,next,guards) => {
        const mode = op === 'read' || op === 'keys' ? 'readonly' : 'readwrite'
        function start(retry) {
            const ready = connect()
            return ready.then(db => {
                let tx
                try { tx = db.transaction('records',mode) }
                catch (error) {
                    // A forced close can precede its close event. Retry only
                    // before a transaction exists. Never replay a write.
                    if (!retry || error.name !== 'InvalidStateError') throw error
                    if (current === ready) current = null
                    return start(false)
                }
                return run(tx)
            })
        }
        function run(tx) {
            return new Promise((resolve,reject) => {
                const store = tx.objectStore('records')
                let output = null
                const profile=op==='read' && other==='profile' ? store.get('profile') : null
                if (op==='clear') store.delete(IDBKeyRange.bound(key,key+'\uffff'))
                else if (op==='keys') {
                    const req=store.getAllKeys(IDBKeyRange.bound(key,key+'\uffff'))
                    req.onsuccess=()=>{output=JSON.stringify(req.result)}
                } else if (op==='prune') {
                    const owner=store.get('profile')
                    owner.onsuccess=()=>{
                        if ((owner.result??null)===expected) store.delete(IDBKeyRange.bound(key,key+'\uffff'))
                    }
                }
                else {
                    const write = (k,old,v) => {
                        if (old===v) return
                        if (v===null) store.delete(k)
                        else store.put(v,k)
                    }
                    const req = store.get(key)
                    req.onsuccess = () => {
                        const before = req.result ?? null
                        if (op==='read') { output=profile ? [before,profile.result??null] : before; return }
                        if (before!==expected) return
                        if (other===null) {
                            write(key,expected,value)
                            output='ok'
                            return
                        }
                        const check = store.get(other)
                        check.onsuccess = () => {
                            if ((check.result ?? null)!==prior) return
                            const rows=guards===null?[]:Object.entries(JSON.parse(guards))
                            const checkNext=i=>{
                                if(i===rows.length){
                                    write(key,expected,value)
                                    write(other,prior,next)
                                    output='ok'
                                    return
                                }
                                const [name,old]=rows[i]
                                const guard=store.get(name)
                                guard.onsuccess=()=>{if((guard.result??null)===old)checkNext(i+1)}
                            }
                            checkNext(0)
                        }
                    }
                }
                tx.oncomplete = () => resolve(JSON.stringify(output))
                tx.onabort = () => reject(tx.error)
            })
        }
        return start(true).catch(() => 'error')
    }
}""")
private external fun createRecordStore(): JsAny

private val records = createRecordStore()

@JsFun("(store,op,key,expected,value,other,prior,next,guards) => store(op,key,expected,value,other,prior,next,guards)")
private external fun submit(store: JsAny, op: String, key: String, expected: String?, value: String?,
    other: String?, prior: String?, next: String?, guards: String?): Promise<JsString>

internal fun transact(op: String, key: String, expected: String?, value: String?,
    other: String?, prior: String?, next: String?, guards: String?) =
    submit(records, op, key, expected, value, other, prior, next, guards)
