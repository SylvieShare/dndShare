package ru.dndshare.preview.maps

import org.jetbrains.skia.*
import ru.dndshare.client.maps.DepthFrame

internal actual fun DepthFrame.previewBytes():ByteArray {
    val bmp=Bitmap()
    try {
        check(bmp.installPixels(ImageInfo(width,height,ColorType.RGBA_8888,ColorAlphaType.UNPREMUL),rgba(),width*4))
        val image=Image.makeFromBitmap(bmp)
        try {
            val encoded=checkNotNull(image.encodeToData(EncodedImageFormat.WEBP,86))
            try { return encoded.bytes } finally { encoded.close() }
        } finally { image.close() }
    } finally { bmp.close() }
}
