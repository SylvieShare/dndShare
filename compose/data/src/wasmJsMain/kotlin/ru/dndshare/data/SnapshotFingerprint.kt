@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package ru.dndshare.data

import kotlinx.coroutines.await
import kotlin.js.*

@JsFun("""async raw => {
    const bytes=await crypto.subtle.digest('SHA-256',new TextEncoder().encode(raw))
    return Array.from(new Uint8Array(bytes),n=>n.toString(16).padStart(2,'0')).join('')
}""")
private external fun snapshotDigest(raw:String):Promise<JsString>

internal actual suspend fun snapshotFingerprint(document:String)=snapshotDigest(document).await<JsString>().toString()
