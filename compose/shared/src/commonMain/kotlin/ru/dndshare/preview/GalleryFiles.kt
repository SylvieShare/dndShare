package ru.dndshare.preview

import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.decodeToImageBitmap
import ru.dndshare.client.character.galleryEntry
import ru.dndshare.client.model.*
import ru.dndshare.data.*

data class PhotoInput(val name:String,val read:suspend ()->ByteArray)
data class PhotoExport(val name:String,val mime:String,val bytes:ByteArray)

internal fun decodeGalleryImage(bytes:ByteArray):ImageBitmap {
    val (width,height)=requireNotNull(rasterSize(bytes))
    require(width in 1..8192 && height in 1..8192 && width.toLong()*height<=16_777_216)
    return bytes.decodeToImageBitmap()
}

private fun ImageBitmap.scaled(edge:Int):ImageBitmap {
    val scale=edge.toFloat()/max(width,height)
    if (scale>=1f) return this
    val size=IntSize(max(1,(width*scale).roundToInt()),max(1,(height*scale).roundToInt()))
    return ImageBitmap(size.width,size.height).also { target ->
        Canvas(target).drawImageRect(this,IntOffset.Zero,IntSize(width,height),IntOffset.Zero,size,
            Paint().apply { filterQuality=FilterQuality.High })
    }
}

/** Process one selected file at a time. Never keep a batch of decoded bitmaps in the sheet. */
internal suspend fun PhotoPicker.prepareGalleryPhoto(input:PhotoInput,photos:Photos):JsonObject {
    val raw=input.read()
    val (full,thumb)=withContext(Dispatchers.Default) {
        val source=decodeGalleryImage(raw)
        var edge=max(source.width,source.height)
        var bytes=raw
        while (bytes.size>8*1024*1024 || edge>4096) {
            ensureActive()
            edge=(edge*.78).toInt()
            require(edge>0)
            bytes=encode(source.scaled(edge))
        }
        bytes to if (edge<=320) bytes else encode(source.scaled(320))
    }
    val preview=photos.galleryImage(thumb,true)
    val image=if (thumb===full) preview else photos.galleryImage(full,false)
    return galleryEntry(input.name,image,preview)
}

internal fun galleryLinks(row:JsonObject,preview:Boolean):List<String> = buildList {
    fun image(id:String,link:String) {
        val url=printImageAddress(row.text(link))
        row.text(id).toLongOrNull()?.takeIf { it>0 }?.let { add("/api/storage/images/$it") }
        if (url!=null) add(url)
    }
    if (preview) image("thumbnailId","thumbnailUrl")
    image("imageId","url")
}.distinct()

internal suspend fun <T> galleryContent(
    row:JsonObject,preview:Boolean,media:Media,cache:ArtworkCache?,decode:(ByteArray)->T,
):T=withContext(Dispatchers.Default) {
    for (url in galleryLinks(row,preview)) {
        try {
            return@withContext if (cache==null) decode(media.image(url))
                else cache.photo(url,preview,{media.image(url)},decode)
        } catch (e:CancellationException) { throw e }
        catch (_:Exception) { /* A copied sheet can have a separate, still valid source URL. */ }
    }
    throw Problem(404,"Не удалось открыть фотографию. Проверьте доступ и подключение.")
}

internal fun galleryExport(name:String,bytes:ByteArray):PhotoExport {
    val (mime,extension)=when {
        rasterSize(bytes,"image/png")!=null -> "image/png" to "png"
        rasterSize(bytes,"image/jpeg")!=null -> "image/jpeg" to "jpg"
        rasterSize(bytes,"image/webp")!=null -> "image/webp" to "webp"
        bytes.size>10 && bytes.decodeToString(0,6) in setOf("GIF87a","GIF89a") -> "image/gif" to "gif"
        bytes.size>16 && bytes.decodeToString(4,12) in setOf("ftypavif","ftypavis") -> "image/avif" to "avif"
        else -> throw Problem(400,"Неизвестный формат фотографии.")
    }
    val title=name.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')
        .filterNot { it.isISOControl() || it in ":*?\"<>|" }.trim(' ','.').take(120).ifBlank { "Фото" }
    return PhotoExport("$title.$extension",mime,bytes)
}
