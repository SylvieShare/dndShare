package ru.dndshare.data

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.dndshare.client.maps.DecalImage
import ru.dndshare.client.maps.decalImage

/** Each adapter can only post to these same-origin API routes. */
class PhotoDestination private constructor(val path: String, val creationIcon: Boolean = false, val decalName: String? = null,val webp:Boolean=false,val svg:Boolean=false) {
    internal companion object {
        fun mapPreview(id:String,signature:String):PhotoDestination {
            require(signature.matches(Regex("[a-f0-9]{64}")))
            return PhotoDestination("/api/maps/"+segment(id)+"/preview?signature="+signature,webp=true)
        }
        fun decal(name:String):PhotoDestination {
            require(name.isNotBlank() && name.length<=100 && name.none { it.isISOControl() })
            return PhotoDestination("/api/maps/decals",decalName=name.trim())
        }
        fun storage(icon: Boolean) = PhotoDestination("/api/storage/images", icon)
        fun character(id: String) = PhotoDestination("/api/char/" + segment(id) + "/icon-image")
        fun dictionary(type:Long,id:Long):PhotoDestination {
            require(type>0 && id>0)
            return PhotoDestination("/api/suggest/$type/$id/svg",svg=true)
        }
        fun item(id: Long, cover: Boolean, version: String): PhotoDestination {
            require(id > 0)
            return PhotoDestination(("/api/items/$id/" + if (cover) "cover-image" else "icon-image").guardedBy(version))
        }
    }
}
fun interface PhotoUpload {
    suspend fun post(png: ByteArray, target: PhotoDestination): Response
}

private val pngHeader = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)

fun checkPortrait(bytes: ByteArray, icon: Boolean) =
    checkPng(bytes, if (icon) 5 else 8, if (icon) 256 else 1600, icon)

fun validateItemImage(bytes: ByteArray) = checkPng(bytes, 5, 2048, false)

private fun checkPng(bytes: ByteArray, limit: Int, max: Int, square: Boolean) {
    if (bytes.size !in 24..limit * 1024 * 1024 || !bytes.copyOfRange(0, 8).contentEquals(pngHeader)) {
        throw Problem(400, "Выберите изображение PNG до $limit МБ.")
    }
    fun int(at: Int) = (0..3).fold(0) { n, i -> n * 256 + (bytes[at + i].toInt() and 255) }
    val width = int(16)
    val height = int(20)
    if (width !in 1..max || height !in 1..max || square && width != height) {
        throw Problem(400, "Недопустимый размер изображения.")
    }
}

class Photos internal constructor(private val sender: PhotoUpload?) {
    suspend fun upload(bytes: ByteArray, icon: Boolean): JsonObject {
        checkPortrait(bytes, icon)
        return send(bytes, icon)
    }

    internal suspend fun dictionary(type:Long,id:Long,icon:DictionaryGlyph):Long {
        val result=post(icon.source.encodeToByteArray(),PhotoDestination.dictionary(type,id))
        return result.text("svg_id").toLongOrNull()?.takeIf { it>0 }
            ?: throw Problem(502,"Не удалось подтвердить загрузку значка.")
    }

    suspend fun mapPreview(id:String,signature:String,webp:ByteArray):String {
        require(webp.size in 12..1048576 && webp.decodeToString(0,4)=="RIFF" && webp.decodeToString(8,12)=="WEBP")
        val target=PhotoDestination.mapPreview(id,signature)
        val reply=try { post(webp,target) } catch (e:Problem) {
            if (e.status==409) throw Problem(409,"Карта изменилась. Откройте превью заново.")
            throw e
        }
        if (reply.text("previewUrl")!=target.path) throw Problem(502,"Не удалось подтвердить превью.")
        return target.path
    }

    suspend fun galleryImage(bytes:ByteArray,thumbnail:Boolean):JsonObject {
        checkPng(bytes,8,if (thumbnail) 320 else 4096,false)
        val data=send(bytes,false)
        val id=data.text("upload_id")
        val url=printImageAddress(data.text("url"))
        if (url==null || ownedImagePath(url) && url!="/api/storage/images/$id")
            throw Problem(502,"Ссылка на фотографию не соответствует загруженному файлу.")
        return data
    }

    suspend fun map(bytes: ByteArray): Long {
        checkPng(bytes, 8, 2048, false)
        return send(bytes, false).text("upload_id").toLong()
    }

    suspend fun decal(bytes:ByteArray,name:String):DecalImage {
        checkPng(bytes,8,2048,false)
        val data=post(bytes,PhotoDestination.decal(name))
        return decalImage(data) ?: throw Problem(502,"Не удалось получить ссылку на декаль.")
    }

    internal suspend fun item(bytes: ByteArray, id: Long, cover: Boolean, version: String) {
        validateItemImage(bytes)
        val slot = if (cover) "cover" else "icon"
        send(bytes, PhotoDestination.item(id,cover,version), slot + "ImageId", slot + "ImageUrl")
    }

    internal suspend fun character(bytes: ByteArray, id: String) {
        checkPortrait(bytes,true)
        send(bytes,PhotoDestination.character(id),"iconImageId","iconImageUrl")
    }

    private suspend fun send(bytes: ByteArray, icon: Boolean) =
        send(bytes, PhotoDestination.storage(icon), "upload_id", "url")

    private suspend fun post(bytes: ByteArray, target: PhotoDestination): JsonObject {
        val api = sender ?: throw Problem(401, "Войдите, чтобы загрузить изображение.")
        val response = api.post(bytes, target)
        if (response.status !in 200..299) throw Problem(response.status, when (response.status) {
            401 -> "Войдите в аккаунт ещё раз."
            403 -> "Недостаточно прав для замены изображения."
            409 -> "Запись изменилась в другом окне. Обновите её перед заменой изображения."
            413 -> "Слишком большой файл."
            400 -> "Сервер отклонил изображение. Проверьте формат и размер."
            else -> "Не удалось загрузить изображение. Попробуйте ещё раз."
        })
        val result = WireJson.parseToJsonElement(response.body).jsonObject
        return result
    }

    private suspend fun send(bytes: ByteArray, target: PhotoDestination, idKey: String, urlKey: String): JsonObject {
        val result=post(bytes,target)
        val id = result.text(idKey).toLongOrNull()?.takeIf { it > 0 }
        val url = result.text(urlKey)
        if (id == null || !url.startsWith("https://") && !url.startsWith("/api/")) {
            throw Problem(502, "Не удалось получить ссылку на изображение.")
        }
        return buildJsonObject { put("url", url); put("upload_id", id) }
    }
}
