package ru.dndshare.preview.maps

import androidx.compose.ui.graphics.*
import kotlinx.coroutines.CancellationException
import org.jetbrains.compose.resources.decodeToImageBitmap
import ru.dndshare.client.maps.*
import ru.dndshare.preview.Media
import ru.dndshare.preview.rasterSize
import kotlin.math.*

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
        val (w,h) = rasterSize(bytes,file.mime) ?: return null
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
