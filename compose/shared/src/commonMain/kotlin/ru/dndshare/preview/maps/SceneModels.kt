package ru.dndshare.preview.maps

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.Res

private val assetPath = Regex("/api/(maps/models|public/sessions/[A-Za-z0-9_-]+/map-models)/[A-Za-z0-9_.-]+/(lod|render)\\?sha=[a-fA-F0-9]{64}")

internal fun JsonObject.propKey(): String? {
    val kind = text("kind")
    if (text("modelId").isNotEmpty() || kind !in props) return null
    return kind + if (kind in interactiveProps && flag("open")) "-open" else "-closed"
}

internal fun TileModel.geometrySources(): List<String> = listOfNotNull(lodUrl,renderUrl).distinct().filter {
    assetPath.matches(it) && (assetBytes?.get(it.substringBefore('?').substringAfterLast('/')) ?: 0L) in 0..Geometry.MAX_BYTES.toLong()
}

/** Keep the same scene key when a lighter file is missing or fails to decode. */
internal suspend fun <T> loadGeometry(sources:List<String>,load:suspend (String)->T?):T? {
    var failure:Exception?=null
    for (url in sources) {
        try {
            load(url)?.let { return it }
        } catch (cancel:CancellationException) { throw cancel }
        catch (error:Exception) { failure=error }
    }
    if (failure!=null) throw failure
    return null
}

@Composable
internal fun sceneModels(document: JsonObject, catalogue: Map<String, TileModel>, threeD: Boolean): Map<String, Mesh> {
    val media = LocalMedia.current
    val cache = LocalSpace.current.artwork
    val resources = remember(media, catalogue, cache) { mutableStateMapOf<String, Mesh>() }
    val rejected = remember(media, catalogue, cache) { mutableSetOf<String>() }
    val visible=remember(document,catalogue,threeD) {
        if (threeD) sceneSources(document,catalogue) else emptyMap()
    }
    LaunchedEffect(visible,media,catalogue,cache) {
        if (visible.isNotEmpty()) loadSceneModels(visible,media,cache,resources,rejected)
    }
    return resources.toMap()
}

internal fun sceneSources(document:JsonObject,catalogue:Map<String,TileModel>):Map<String,List<String>> = buildMap {
    document.rows("objects").forEach { it.propKey()?.let { key -> put(key,listOf(key)) } }
    (document.rows("objects") + document.rows("tiles")).asSequence().map { it.text("modelId") }.distinct()
        .mapNotNull { catalogue[it]?.geometrySources() }.filter { it.isNotEmpty() }.take(24)
        .forEach { put(it.first(),it) }
}

internal suspend fun loadSceneModels(visible:Map<String,List<String>>,media:Media,cache:ru.dndshare.data.ArtworkCache,
                                     resources:MutableMap<String,Mesh>,rejected:MutableSet<String> = mutableSetOf()) {
    resources.keys.toList().filterNot { it in visible }.forEach { resources.remove(it) }
    var budget = 76000 - resources.values.sumOf { it.faces.size }
    var bytes = 36 * 1024 * 1024
    var pixels = 4 * 1024 * 1024 - resources.values.sumOf { it.pixels }
    for ((key,sources) in visible) {
        if (key in resources || key in rejected || budget <= 0 || bytes <= 0) continue
        try {
            val mesh = withContext(Dispatchers.Default) {
                fun read(raw: ByteArray): Mesh? {
                    bytes -= raw.size
                    return Geometry.read(raw)
                }
                val parsed = if (key.startsWith("/")) loadGeometry(sources) { url ->
                    if (bytes<=0) null else cache.model(url,{ media.image(url) },::read)
                } else read(Res.readBytes("files/props/$key.glb"))
                parsed?.withTextures { file ->
                    decodeMaterial(file,media,pixels)?.also { pixels -= it.argb.size }
                }
            }
            if (mesh == null) rejected += key
            else if (mesh.faces.size <= budget) {
                resources[key] = mesh
                budget -= mesh.faces.size
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* The footprint is available offline. Try again on the next visit. */ }
        yield()
    }
}
