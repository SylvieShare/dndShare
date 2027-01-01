@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package ru.dndshare.preview

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import kotlin.io.encoding.Base64
import kotlin.js.Promise
import kotlinx.coroutines.await
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import ru.dndshare.data.*
import ru.dndshare.client.model.DictionaryGlyph

@JsFun("""(multiple,accept) => new Promise(resolve => {
    const input=document.createElement('input')
    input.type='file'
    input.accept=accept
    input.multiple=multiple
    input.oncancel=()=>resolve([])
    input.onchange=()=>resolve(Array.from(input.files))
    input.click()
})""")
private external fun selectPhotos(multiple:Boolean,accept:String):Promise<JsAny>

@JsFun("""async (files,limit) => {
    if (files[0].size>limit) return 'size'
    try {return await files[0].text()} catch {return 'invalid'}
}""")
private external fun svgText(files:JsAny,limit:Int):Promise<JsString>

@JsFun("(files) => files.length")
private external fun fileCount(files:JsAny):Int
@JsFun("(files,index) => files[index].name")
private external fun fileName(files:JsAny,index:Int):String

@JsFun("""async (files,index,limit,edge) => {
    const file=files[index]
    if(file.size>limit)return 'size'
    let image
    try {
        image=await createImageBitmap(file)
        const canvas=document.createElement('canvas')
        const scale=Math.min(1,edge/Math.max(image.width,image.height))
        canvas.width=Math.max(1,Math.round(image.width*scale))
        canvas.height=Math.max(1,Math.round(image.height*scale))
        canvas.getContext('2d').drawImage(image,0,0,canvas.width,canvas.height)
        return canvas.toDataURL('image/png').split(',')[1]||'invalid'
    } catch {return 'invalid'} finally {if(image)image.close()}
}""")
private external fun photoContents(files:JsAny,index:Int,limit:Int,edge:Int):Promise<JsString>

@JsFun("""(encoded,mime,name) => {
    const raw=atob(encoded)
    const bytes=Uint8Array.from(raw,c=>c.charCodeAt(0))
    const url=URL.createObjectURL(new Blob([bytes],{type:mime}))
    const a=document.createElement('a')
    a.href=url
    a.download=name
    document.body.appendChild(a)
    a.click()
    a.remove()
    setTimeout(()=>URL.revokeObjectURL(url),30000)
}""")
private external fun downloadImage(encoded:String,mime:String,name:String)

@JsFun("""async (encoded, path, icon, decalName, controller) => {
    try {
        const form = new FormData()
        if (decalName!==null) {
            form.append("name",decalName)
            form.append("category","custom")
        }
        const raw = atob(encoded)
        const buffer = new Uint8Array(raw.length)
        for(let i=0;i<raw.length;i++) buffer[i]=raw.charCodeAt(i)
        const svg=path.endsWith('/svg')
        form.append('file',new Blob([buffer],{type:svg?'image/svg+xml':'image/png'}),svg?'icon.svg':'portrait.png')
        if (icon) form.append('purpose','character_icon')
        const r = await fetch(path, {
            method:'POST', body:path.includes('/preview?signature=')?new Blob([buffer],{type:'image/webp'}):form, credentials:'same-origin', cache:'no-store',
            signal:controller?.signal ?? AbortSignal.timeout(60000), redirect:'error'
        })
        return JSON.stringify({status:r.status,body:r.ok ? await r.text() : ''})
    } catch { return JSON.stringify({status:0,body:''}) }
}""")
private external fun postPhoto(encoded: String, path: String, icon: Boolean, decalName: String?,controller:JsAny?): Promise<JsString>

internal object BrowserPhotos : PhotoPicker, PhotoUpload {
    override val supportsDrop = true
    @Composable
    override fun dropTarget(limit: Int, enabled: Boolean, dropped: (suspend () -> ByteArray) -> Unit): Modifier =
        browserPhotoDrop(enabled) { files -> dropped { load(files, 0, limit, 2048) } }

    override suspend fun pickSvg():String? {
        val files=selectPhotos(false,"image/svg+xml,.svg").await<JsAny>()
        if (fileCount(files)==0) return null
        val value=svgText(files,DictionaryGlyph.MaxBytes).await<JsString>().toString()
        if (value=="size") throw Problem(413,"Выберите SVG до 512 КБ.")
        return value
    }

    override suspend fun pick(limit:Int):ByteArray? {
        val files=selectPhotos(false,"image/*").await<JsAny>()
        return if(fileCount(files)==0) null else load(files,0,limit,2048)
    }

    override suspend fun selectGallery(consume:suspend (PhotoInput)->Unit) {
        val files=selectPhotos(true,"image/*").await<JsAny>()
        for (i in 0 until fileCount(files)) {
            consume(PhotoInput(fileName(files,i)) { load(files,i,32*1024*1024,4096) })
        }
    }

    private suspend fun load(files:JsAny,i:Int,limit:Int,edge:Int):ByteArray =
        when (val encoded=photoContents(files,i,limit,edge).await<JsString>().toString()) {
            "size" -> throw Problem(413,"Файл слишком большой.")
            "invalid" -> throw Problem(400,"Не удалось открыть изображение.")
            else -> Base64.decode(encoded)
        }

    override suspend fun saveImage(file:PhotoExport) = downloadImage(Base64.encode(file.bytes),file.mime,file.name)

    override fun encode(image: ImageBitmap): ByteArray {
        val bitmap = Image.makeFromBitmap(image.asSkiaBitmap())
        try {
            val encoded = requireNotNull(bitmap.encodeToData(EncodedImageFormat.PNG))
            try { return encoded.bytes } finally { encoded.close() }
        } finally { bitmap.close() }
    }

    override suspend fun post(png: ByteArray, target: PhotoDestination): Response =
        kotlinx.serialization.json.Json.decodeFromString<Response>(previewRequest(target.webp,60000) {
            postPhoto(Base64.encode(png),target.path,target.creationIcon,target.decalName,it)
        })
}
