package ru.dndshare.preview.maps

import androidx.compose.ui.graphics.*
import kotlinx.coroutines.CancellationException
import org.jetbrains.compose.resources.decodeToImageBitmap
import ru.dndshare.client.maps.*
import ru.dndshare.preview.Media
import kotlin.math.*

/** Restrict platform image decoders to small, embedded color maps. */
private fun dimensions(data: ByteArray, mime: String): Pair<Int,Int>? {
    if (data.size<30) return null
    fun b(i: Int) = data[i].toInt() and 255
    fun be(i: Int) = (b(i) shl 8) or b(i+1)
    fun le(i: Int) = b(i) or (b(i+1) shl 8)
    fun le24(i: Int) = le(i) or (b(i+2) shl 16)
    if (mime=="image/png" && b(0)==137 && data.decodeToString(1,4)=="PNG" &&
        data.decodeToString(12,16)=="IHDR" && be(16)==0 && be(20)==0)
        return be(18) to be(22)
    if (mime=="image/webp" && data.decodeToString(0,4)=="RIFF" && data.decodeToString(8,12)=="WEBP")
        return when (data.decodeToString(12,16)) {
            "VP8X" -> le24(24)+1 to le24(27)+1
            "VP8L" -> ((le(21) and 16383)+1) to (((le24(22) ushr 6) and 16383)+1)
            "VP8 " -> (le(26) and 16383) to (le(28) and 16383)
            else -> null
        }
    if (mime=="image/jpeg" && be(0)==0xffd8) {
        var i=2
        while (i+9<data.size && b(i)==255) {
            val marker = b(i+1)
            if (marker==255) { i++;continue }
            if (marker==0xda || marker==0xd9) break
            if (marker in 0xc0..0xc3) return be(i+7) to be(i+5)
            val length=be(i+2)
            if (length<2) return null
            i+=length+2
        }
    }
    return null
}

internal suspend fun decodeMaterial(file: EmbeddedTexture,media: Media,budget: Int): TexturePixels? {
    if (budget<=0) return null
    try {
        val bytes = file.bytes
        if (file.mime=="image/ktx2") {
            val level = BasisLevel.select(bytes) ?: return null
            if (level.width*level.height>budget) return null
            val pixels = media.basis(bytes,level.index,level.width,level.height) ?: return null
            return TexturePixels.rgba(level,pixels)
        }
        val (w,h) = dimensions(bytes,file.mime) ?: return null
        if (w !in 1..2048 || h !in 1..2048) return null
        val ratio = min(1f,256f/max(w,h))
        val width = maxOf(1,(w*ratio).roundToInt())
        val height = maxOf(1,(h*ratio).roundToInt())
        if (width*height>budget) return null
        val image = bytes.decodeToImageBitmap()
        if (image.width!=w || image.height!=h) return null
        val pixels = IntArray(width*height)
        val scaled = if (width==w && height==h) image else ImageBitmap(width,height).also { target ->
            Canvas(target).drawImageRect(image,dstSize=androidx.compose.ui.unit.IntSize(width,height),
                paint=Paint().apply { filterQuality=FilterQuality.Medium })
        }
        scaled.readPixels(pixels)
        return TexturePixels(width,height,pixels)
    } catch (e: CancellationException) { throw e }
    catch (_: Exception) { return null }
}
