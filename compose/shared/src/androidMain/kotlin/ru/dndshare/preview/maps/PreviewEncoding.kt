package ru.dndshare.preview.maps

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import ru.dndshare.client.maps.DepthFrame

@Suppress("DEPRECATION")
internal actual fun DepthFrame.previewBytes():ByteArray {
    val bitmap=Bitmap.createBitmap(colors,width,height,Bitmap.Config.ARGB_8888)
    return try {
        ByteArrayOutputStream().use { out->
            check(bitmap.compress(Bitmap.CompressFormat.WEBP,86,out))
            out.toByteArray()
        }
    } finally { bitmap.recycle() }
}
