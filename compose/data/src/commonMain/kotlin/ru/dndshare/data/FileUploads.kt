package ru.dndshare.data

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

/** Only these multipart destinations may receive a file selected by the user.
 * Images for portraits, icons and decals keep their own crop/encode step. */
enum class UploadKind(val family:String,val path:String,val limitMb:Int) {
    Audio("audio","/api/music/tracks",50),
    Image("image","/api/storage/images",15),
    Video("video","/api/storage/videos",100);

    val limitBytes get()=limitMb*1024*1024
    fun accepts(mime:String)=mime.matches(Regex("$family/[A-Za-z0-9.+_-]+"))
}

fun interface UploadPicker {
    /** Select one file and post with the platform's same-origin session. A cancelled choice returns 204. */
    suspend fun upload(kind:UploadKind):Response
}

data class Attachment(val id:Long,val url:String)

suspend fun UploadPicker.attachment(kind:UploadKind):Attachment? {
    require(kind!=UploadKind.Audio)
    val result=upload(kind)
    if (result.status==204) return null
    if (result.status !in 200..299) throw Problem(result.status,when (result.status) {
        400 -> "Неподходящий формат файла."
        401 -> "Войдите в аккаунт ещё раз."
        403 -> "Недостаточно прав для добавления файла."
        409 -> "Завершите выбор предыдущего файла."
        413 -> "Выберите файл до "+kind.limitMb+" МБ."
        else -> "Не удалось загрузить файл. Выбранный материал сохранён в форме."
    })
    val data=runCatching { WireJson.parseToJsonElement(result.body).jsonObject }.getOrNull()
    val id=data?.text("upload_id")?.toLongOrNull()?.takeIf { it>0 }
    val link=data?.text("url").orEmpty()
    val local=when(kind) {
        UploadKind.Image -> "/api/storage/images/$id"
        UploadKind.Video -> "/api/storage/videos/$id"
    }
    if (id==null || link.length !in 1..4096 || link.any { it.isWhitespace() || it.isISOControl() || it=='\\' } ||
        ".." in link || '#' in link ||
        link!=local && link!="https://dndshare.ru"+local && !link.startsWith("https://storage.yandexcloud.net/dndshare/"))
        throw Problem(502,"Не удалось проверить ссылку на файл.")
    return Attachment(id,link)
}
