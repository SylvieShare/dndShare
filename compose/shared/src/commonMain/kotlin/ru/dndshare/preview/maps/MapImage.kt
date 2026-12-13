package ru.dndshare.preview.maps

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.decodeToImageBitmap
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun MapImage(doc: JsonObject, modifier: Modifier) {
    val url = doc["image"].objectValue().text("url")
    val media = LocalMedia.current
    if (!url.startsWith("/api/")) { ShareHint("Изображение карты недоступно."); return }
    val request = rememberRequest(media, url) { media.image(url).decodeToImageBitmap() }
    Loaded(request) { image ->
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        val gestures = rememberTransformableState { _, zoom, pan, _ ->
            scale = (scale * zoom).coerceIn(.35f, 20f)
            offset += pan
        }
        Box(modifier.clipToBounds().transformable(gestures)) {
            Image(image, "Карта", Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
            }, contentScale = ContentScale.Fit)
            ShareSecondaryButton({ scale = 1f; offset = Offset.Zero }, Modifier.align(Alignment.BottomCenter)) { Text("Вписать") }
        }
    }
}
