package ru.dndshare.preview

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.jetbrains.compose.resources.decodeToImageBitmap
import ru.sylvieshare.ui.*
import ru.dndshare.data.printImageAddress

@Composable
internal fun HandbookArtwork(url: String?, name: String, modifier: Modifier = Modifier.size(56.dp)) =
    Artwork(url, name, modifier, handbook = true)

@Composable
internal fun Artwork(url: String?, name: String, modifier: Modifier = Modifier.size(56.dp), handbook: Boolean = false, fit: Boolean = false, character: Boolean = false) {
    val media = LocalMedia.current
    val cache = if (handbook) LocalSpace.current.artwork else null
    val memory = LocalArtworkMemory.current
    val address = url?.let(::printImageAddress)
    val picture by key(memory, url, cache) {
        produceState(address?.let(memory::peek)) {
            if (value != null || url == null) return@produceState
            suspend fun load(): ImageBitmap = withContext(Dispatchers.Default) {
                if (cache == null) media.image(url).decodeToImageBitmap()
                else cache.handbook(url, { media.image(url) }) { it.decodeToImageBitmap() }
            }
            if (address != null) {
                value = memory.load(address, character, ::load)
            } else if (url.startsWith("/api/") || url.startsWith("https://dndshare.ru/") ||
                url.startsWith("https://storage.yandexcloud.net/")) {
                try { value = load() }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { value = null }
            }
        }
    }
    Box(if (fit) modifier else modifier.clip(MaterialTheme.shapes.medium), contentAlignment = Alignment.Center) {
        val image = picture
        if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = if (fit) ContentScale.Fit else ContentScale.Crop)
        else Text(name.take(1).uppercase(), color = Share.colors.highlight, fontWeight = FontWeight.Bold)
    }
}
