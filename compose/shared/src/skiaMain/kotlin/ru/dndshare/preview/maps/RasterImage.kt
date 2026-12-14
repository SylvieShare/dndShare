package ru.dndshare.preview.maps

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import org.jetbrains.skia.*
import ru.dndshare.client.maps.DepthFrame

internal actual fun DepthFrame.texture(): ImageBitmap {
    val bitmap = Bitmap()
    val info = ImageInfo(width,height,ColorType.RGBA_8888,ColorAlphaType.UNPREMUL)
    check(bitmap.installPixels(info,rgba(),width*4))
    bitmap.setImmutable()
    return bitmap.asComposeImageBitmap()
}
