package ru.dndshare.preview

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.net.Uri
import android.app.Activity
import android.content.Intent
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.*
import ru.dndshare.data.Problem
import ru.dndshare.client.model.DictionaryGlyph

/** Owned by the Activity. No filesystem or photo-library permission is required. */
internal class AndroidPhotos(private val activity: ComponentActivity) : PhotoPicker {
    private var waiting: CompletableDeferred<Uri?>? = null
    private val open = activity.registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        waiting?.complete(uri)
    }

    private var multiple:CompletableDeferred<List<Uri>>?=null
    private val photos=activity.registerForActivityResult(ActivityResultContracts.GetMultipleContents()) {
        multiple?.complete(it)
    }
    private var destination:CompletableDeferred<Uri?>?=null
    private val save=activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        destination?.complete(result.data?.data?.takeIf { result.resultCode==Activity.RESULT_OK })
    }

    override suspend fun selectGallery(consume:suspend (PhotoInput)->Unit) {
        check(multiple==null)
        val deferred=CompletableDeferred<List<Uri>>()
        multiple=deferred
        val selected=try {
            photos.launch("image/*")
            deferred.await()
        } finally { multiple=null }
        for (uri in selected) {
            if (uri.scheme!="content") continue
            val name=withContext(Dispatchers.IO) {
                try {
                    activity.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    }
                } catch (_:Exception) { null }
            }
            consume(PhotoInput(name ?: "Фото") { load(uri,32*1024*1024,4096) })
        }
    }

    override suspend fun saveImage(file:PhotoExport) {
        check(destination==null)
        val selected=CompletableDeferred<Uri?>()
        destination=selected
        val uri=try {
            save.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type=file.mime
                putExtra(Intent.EXTRA_TITLE,file.name)
            })
            selected.await()
        } finally { destination=null }
        if (uri==null) return
        withContext(Dispatchers.IO) {
            require(uri.scheme=="content")
            val stream=activity.contentResolver.openOutputStream(uri,"wt") ?: throw Problem(400,"Не удалось создать файл.")
            stream.use { it.write(file.bytes) }
        }
    }

    override suspend fun pickSvg():String? {
        val uri=choose("image/svg+xml") ?: return null
        return try { readBytes(uri,DictionaryGlyph.MaxBytes).decodeToString(throwOnInvalidSequence=true) }
        catch (_:java.nio.charset.CharacterCodingException) { throw Problem(400,"Выберите SVG в кодировке UTF-8.") }
    }

    override suspend fun pick(limit:Int):ByteArray? =
        choose("image/*")?.let { load(it,limit,2048) }

    private suspend fun choose(mime:String):Uri? {
        check(waiting == null)
        val result = CompletableDeferred<Uri?>()
        waiting = result
        val uri = try {
            open.launch(mime)
            result.await()
        } finally { waiting = null }
        return uri
    }

    private suspend fun readBytes(uri:Uri,limit:Int):ByteArray {
        return withContext(Dispatchers.IO) {
            require(uri.scheme == "content")
            val input = activity.contentResolver.openInputStream(uri) ?: throw Problem(400, "Не удалось открыть изображение.")
            input.use {
                val out = ByteArrayOutputStream()
                val block = ByteArray(16384)
                while (true) {
                    ensureActive()
                    val n = it.read(block)
                    if (n < 0) break
                    if (out.size() + n > limit) throw Problem(413, "Файл слишком большой.")
                    out.write(block, 0, n)
                }
                out.toByteArray()
            }
        }
    }

    private suspend fun load(uri:Uri,limit:Int,edge:Int):ByteArray {
        return withContext(Dispatchers.IO) {
            val photo=decodeOriented(readBytes(uri,limit),edge)
            try { png(photo) } finally { photo.recycle() }
        }
    }

    private fun png(bitmap: Bitmap): ByteArray = ByteArrayOutputStream().use {
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        it.toByteArray()
    }

    override fun encode(image: ImageBitmap): ByteArray = png(image.asAndroidBitmap())
}

internal fun photoOrientation(raw:ByteArray)=runCatching {
    ExifInterface(ByteArrayInputStream(raw)).getAttributeInt(ExifInterface.TAG_ORIENTATION,1)
}.getOrDefault(1)

internal fun decodeOriented(raw:ByteArray,edge:Int):Bitmap {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(raw, 0, raw.size, options)
    if (options.outWidth <= 0 || options.outHeight <= 0) throw Problem(400, "Неподдерживаемое изображение.")
    while (maxOf(options.outWidth, options.outHeight).toLong() > edge.toLong()*options.inSampleSize.coerceAtLeast(1)) {
        options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
    }
    options.inJustDecodeBounds = false
    val bitmap = BitmapFactory.decodeByteArray(raw, 0, raw.size, options)
        ?: throw Problem(400, "Не удалось прочитать изображение.")
    val orientation=photoOrientation(raw)
    val transform = Matrix().apply {
        when (orientation) {
            2 -> setScale(-1f, 1f)
            3 -> setRotate(180f)
            4 -> setScale(1f, -1f)
            5 -> { setRotate(90f); postScale(-1f, 1f) }
            6 -> setRotate(90f)
            7 -> { setRotate(-90f); postScale(-1f, 1f) }
            8 -> setRotate(-90f)
        }
    }
    val normalized = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, transform, true)
    if (normalized!==bitmap) bitmap.recycle()
    return normalized
}
