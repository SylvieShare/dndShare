package ru.dndshare.preview.maps

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import ru.dndshare.client.maps.DepthFrame

internal actual fun DepthFrame.texture(): ImageBitmap =
    Bitmap.createBitmap(colors,width,height,Bitmap.Config.ARGB_8888).asImageBitmap()
