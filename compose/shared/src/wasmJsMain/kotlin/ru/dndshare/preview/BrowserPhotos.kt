@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package ru.dndshare.preview

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import kotlin.io.encoding.Base64
import kotlin.js.Promise
import kotlinx.coroutines.await
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import ru.dndshare.data.*

@JsFun("""limit => new Promise(resolve => {
    const input = document.createElement('input')
    input.type = 'file'
    input.accept = 'image/*'
    input.oncancel = () => resolve('')
    input.onchange = async () => {
        const file = input.files[0]
        if (!file) return resolve('')
        if (file.size > limit) return resolve('size')
        let image
        try {
            image = await createImageBitmap(file)
            const canvas = document.createElement('canvas')
            const scale = Math.min(1, 2048 / Math.max(image.width, image.height))
            canvas.width = Math.max(1, Math.round(image.width*scale))
            canvas.height = Math.max(1, Math.round(image.height*scale))
            canvas.getContext('2d').drawImage(image, 0, 0, canvas.width, canvas.height)
            resolve(canvas.toDataURL('image/png').split(',')[1])
        } catch { resolve('invalid') } finally { if(image) image.close() }
    }
    input.click()
})""")
private external fun selectPhoto(limit: Int): Promise<JsString>

@JsFun("""async (encoded, path, icon, decalName) => {
    try {
        const form = new FormData()
        if (decalName!==null) {
            form.append("name",decalName)
            form.append("category","custom")
        }
        const raw = atob(encoded)
        const buffer = new Uint8Array(raw.length)
        for(let i=0;i<raw.length;i++) buffer[i]=raw.charCodeAt(i)
        form.append('file', new Blob([buffer], {type:'image/png'}), 'portrait.png')
        if (icon) form.append('purpose','character_icon')
        const r = await fetch(path, {
            method:'POST', body:form, credentials:'same-origin', cache:'no-store',
            signal:AbortSignal.timeout(60000), redirect:'error'
        })
        return JSON.stringify({status:r.status,body:r.ok ? await r.text() : ''})
    } catch { return JSON.stringify({status:0,body:''}) }
}""")
private external fun postPhoto(encoded: String, path: String, icon: Boolean, decalName: String?): Promise<JsString>

internal object BrowserPhotos : PhotoPicker, PhotoUpload {
    override suspend fun pick(limit: Int) = when (val encoded = selectPhoto(limit).await<JsString>().toString()) {
        "" -> null
        "size" -> throw Problem(413, "Файл слишком большой.")
        "invalid" -> throw Problem(400, "Не удалось открыть изображение.")
        else -> Base64.decode(encoded)
    }
    override fun encode(image: ImageBitmap): ByteArray {
        val bitmap = Image.makeFromBitmap(image.asSkiaBitmap())
        try {
            val encoded = requireNotNull(bitmap.encodeToData(EncodedImageFormat.PNG))
            try { return encoded.bytes } finally { encoded.close() }
        } finally { bitmap.close() }
    }

    override suspend fun post(png: ByteArray, target: PhotoDestination): Response =
        kotlinx.serialization.json.Json.decodeFromString<Response>(postPhoto(Base64.encode(png), target.path, target.creationIcon, target.decalName).await<JsString>().toString())
}
