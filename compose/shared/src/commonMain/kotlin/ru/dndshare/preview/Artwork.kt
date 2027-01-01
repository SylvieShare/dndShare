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
import kotlinx.coroutines.flow.first
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.Res
import ru.dndshare.resources.character_placeholder
import ru.sylvieshare.ui.*
import ru.dndshare.data.ArtworkCache
import ru.dndshare.data.Workspace
import ru.dndshare.data.explanation
import ru.dndshare.data.printImageAddress
import ru.dndshare.data.isModelPreview

@Composable
internal fun HandbookArtwork(url: String?, name: String, modifier: Modifier = Modifier.size(56.dp)) =
    Artwork(url, name, modifier, handbook = true)

@Composable
internal fun Artwork(url: String?, name: String, modifier: Modifier = Modifier.size(56.dp), handbook: Boolean = false, fit: Boolean = false, character: Boolean = false,
    alignment: Alignment = Alignment.Center,
    fallback: (@Composable () -> Unit)? = null,
) {
    val media = LocalMedia.current
    val preview=isModelPreview(url)
    val cache = if (handbook || preview) LocalSpace.current.artwork else null
    val memory = if (handbook || character) LocalArtworkMemory.current
        else LocalSessionArtwork.current ?: LocalArtworkMemory.current
    val address = if (preview) url else url?.let(::printImageAddress)
    val picture by key(memory, url, cache) {
        produceState(address?.let(memory::peek)) {
            if (value != null || url == null) return@produceState
            suspend fun load() = decodeArtwork(media, cache, url, memory)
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
        if (image != null) Image(image, null, Modifier.fillMaxSize(), alignment = alignment, contentScale = if (fit) ContentScale.Fit else ContentScale.Crop)
        else if (fallback != null) fallback()
        else if (character) Image(painterResource(Res.drawable.character_placeholder), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        else Text(name.take(1).uppercase(), color = Share.colors.highlight, fontWeight = FontWeight.Bold)
    }
}

private suspend fun decodeArtwork(
    media: Media, cache: ArtworkCache?, url: String, memory: ArtworkMemory<ImageBitmap>,
): ImageBitmap {
    var write: (suspend () -> Unit)? = null
    val image = withContext(Dispatchers.Default) {
        if (cache == null) media.image(url).decodeToImageBitmap()
        else if (url.startsWith("/api/maps/models/")) cache.preview(url,{ media.image(url) }) { it.decodeToImageBitmap() }
        else cache.handbook(url, { media.image(url) }, deferWrite = { write = it }) { it.decodeToImageBitmap() }
    }
    write?.let(memory::deferWrite)
    return image
}

@Composable
internal fun DictionaryArtworkSync(space: Workspace, media: Media, sources: List<Long>, enabled: Boolean) {
    LaunchedEffect(space, media, sources, enabled) {
        if (!enabled || sources.isEmpty()) return@LaunchedEffect
        val revisions=space.catalogue.revision
        // New editions arrive in quick succession. Finish the current batch
        // before refreshing the list, without restarting downloads in flight.
        while (true) {
            val current=revisions.value
            val complete = try {
                withContext(Dispatchers.Default) {
                    val urls = space.catalogue.dictionaryIconUrls(sources)
                    space.artwork.syncDictionaryIcons(urls, media::image) { bytes ->
                        bytes.decodeToImageBitmap()
                        true
                    }
                }
            } catch (e: Exception) {
                e.explanation()
                false
            }
            if (complete) revisions.first { it!=current }
            else withTimeoutOrNull(60_000) { revisions.first { it!=current } }
        }
    }
}

@Composable
internal fun handbookArtworkReady(urls: List<String>): Boolean {
    val media = LocalMedia.current
    val cache = LocalSpace.current.artwork
    val memory = LocalArtworkMemory.current
    val images = remember(urls) { urls.mapNotNull { url -> printImageAddress(url)?.let { it to url } }.distinctBy { it.first } }
    return key(memory, cache, media, images) {
        val cached = remember { images.all { (address) -> memory.peek(address) != null } }
        produceState(cached) {
            if (value) return@produceState
            withTimeoutOrNull(900) {
                coroutineScope {
                    images.map { (address, url) -> async { memory.load(address) { decodeArtwork(media, cache, url, memory) } } }
                        .awaitAll()
                }
            }
            value = true
        }.value
    }
}
