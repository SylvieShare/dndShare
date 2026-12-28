package ru.dndshare.preview

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*
import ru.dndshare.data.*

/** A per-login cache of encoded images. A completed request from a previous login cannot
 * recreate a deleted entry. Only the displayed image and the transition are kept decoded. */
internal class CoverImages(context:Context,private val media:AndroidServices):CoverLoader<Bitmap> {
    private val directory=File(context.cacheDir,"display-images")
    private val disk=Mutex()
    private val slots=List(12) { Mutex() }
    @Volatile private var namespace=UUID.randomUUID().toString()

    fun clear(scope:CoroutineScope) {
        namespace=UUID.randomUUID().toString()
        scope.launch(Dispatchers.IO) {
            disk.withLock {
                directory.listFiles()?.filterNot { it.name.startsWith(namespace) }?.forEach { it.delete() }
            }
        }
    }

    private fun dimensions(bytes:ByteArray):CoverSize {
        val options=BitmapFactory.Options().apply { inJustDecodeBounds=true }
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
        val w=options.outWidth
        val h=options.outHeight
        require(w in 1..65535 && h in 1..65535)
        return if (photoOrientation(bytes) in 5..8) CoverSize(h,w) else CoverSize(w,h)
    }

    private suspend fun bytes(url:String,session:String):ByteArray {
        require(printImageAddress(url)==url)
        val hash=MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).toHexString()
        val file=File(directory,"$session-$hash")
        return slots[hash.first().code%slots.size].withLock {
            currentCoroutineContext().ensureActive()
            check(session==namespace)
            val cached=disk.withLock {
                if (file.isFile && file.length() in 1..LIMIT.toLong()) {
                    file.setLastModified(System.currentTimeMillis())
                    file.readBytes()
                } else null
            }
            if (cached!=null) return@withLock cached
            val data=media.imageBytes(url,LIMIT)
            dimensions(data)
            disk.withLock {
                currentCoroutineContext().ensureActive()
                check(session==namespace)
                try {
                    directory.mkdirs()
                    val temp=File.createTempFile("photo-",".part",directory)
                    try {
                        temp.writeBytes(data)
                        if (!temp.renameTo(file)) throw java.io.IOException()
                    } finally { temp.delete() }
                    var used=file.length()
                    directory.listFiles()?.filterNot { it==file }?.sortedByDescending { it.lastModified() }?.forEach {
                        used+=it.length()
                        if (used>256L*1024*1024) it.delete()
                    }
                } catch (_:java.io.IOException) { /* A full cache must not prevent a live presentation. */ }
            }
            data
        }
    }

    private suspend fun <T> read(urls:List<String>,decode:(ByteArray)->T):T {
        val session=namespace
        return withContext(Dispatchers.IO) {
            for (url in urls) {
                ensureActive()
                if (session!=namespace) throw CancellationException()
                try { return@withContext decode(bytes(url,session)) }
                catch (e:CancellationException) { throw e }
                catch (_:Exception) { /* The full URL may still work if the local ID expired. */ }
            }
            throw Problem(404,"Не удалось открыть фотографию.")
        }
    }

    override suspend fun size(photo:CoverPhoto)=read(photo.preview.ifEmpty { photo.full },::dimensions)
    override suspend fun load(photo:CoverPhoto)=read(photo.full) { decodeOriented(it,2560) }
    override suspend fun prefetch(photo:CoverPhoto) { read(photo.full) { Unit } }

    private companion object { const val LIMIT=30*1024*1024 }
}
