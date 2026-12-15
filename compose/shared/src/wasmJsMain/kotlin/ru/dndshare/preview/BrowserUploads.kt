@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)
package ru.dndshare.preview

import kotlin.js.*
import kotlinx.coroutines.await
import kotlinx.serialization.json.Json
import ru.dndshare.data.*

@JsFun("""(family,path,limit) => new Promise(resolve => {
    const input=document.createElement('input')
    const finish=(status,body='')=>resolve(JSON.stringify({status,body}))
    input.type='file'
    input.accept=family+'/*'
    input.oncancel=()=>finish(204)
    input.onchange=async()=>{
        const file=input.files[0]
        if(!file)return finish(204)
        if(!file.type.startsWith(family+'/')||!file.size)return finish(400)
        if(file.size>limit)return finish(413)
        try {
            const form=new FormData()
            form.append('file',file)
            const response=await fetch(path,{method:'POST',body:form,credentials:'same-origin',
                cache:'no-store',redirect:'error',signal:AbortSignal.timeout(180000)})
            finish(response.status,response.ok && family!=='audio'?await response.text():'')
        } catch { finish(0) }
    }
    input.click()
})""")
private external fun uploadFile(family:String,path:String,limit:Int):Promise<JsString>

internal object BrowserUploads:UploadPicker {
    override suspend fun upload(kind:UploadKind):Response {
        val raw=uploadFile(kind.family,kind.path,kind.limitBytes).await<JsString>().toString()
        return Json.decodeFromString<Response>(raw)
    }
}
