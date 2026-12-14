package ru.dndshare.preview

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.*
import ru.dndshare.data.Problem

/** Owned by the Activity. No filesystem or photo-library permission is required. */
internal class AndroidPhotos(private val activity: ComponentActivity) : PhotoPicker {
    private var waiting: CompletableDeferred<Uri?>? = null
    private val open = activity.registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        waiting?.complete(uri)
    }

    override suspend fun pick(limit: Int): ByteArray? {
        check(waiting == null)
        val result = CompletableDeferred<Uri?>()
        waiting = result
        val uri = try {
            open.launch("image/*")
            result.await()
        } finally { waiting = null }
        if (uri == null) return null
        return withContext(Dispatchers.IO) {
            require(uri.scheme == "content")
            val input = activity.contentResolver.openInputStream(uri) ?: throw Problem(400, "Не удалось открыть изображение.")
            val raw = input.use {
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
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, options)
            if (options.outWidth <= 0 || options.outHeight <= 0) throw Problem(400, "Неподдерживаемое изображение.")
            while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize.coerceAtLeast(1) > 2048) {
                options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
            }
            options.inJustDecodeBounds = false
            val bitmap = BitmapFactory.decodeByteArray(raw, 0, raw.size, options)
                ?: throw Problem(400, "Не удалось прочитать изображение.")
            val orientation = runCatching {
                ExifInterface(ByteArrayInputStream(raw)).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
            }.getOrDefault(1)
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
            try { png(normalized) } finally {
                if (normalized !== bitmap) normalized.recycle()
                bitmap.recycle()
            }
        }
    }

    private fun png(bitmap: Bitmap): ByteArray = ByteArrayOutputStream().use {
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        it.toByteArray()
    }

    override fun encode(image: ImageBitmap): ByteArray = png(image.asAndroidBitmap())
}
