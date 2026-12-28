package ru.dndshare.preview

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal val LocalArtworkMemory = staticCompositionLocalOf<ArtworkMemory<ImageBitmap>> {
    error("Artwork memory is missing")
}

// Session attachments live only for the lifetime of the authorized GM view.
// Portraits and dictionary icons continue to use the account pool.
internal val LocalSessionArtwork = staticCompositionLocalOf<ArtworkMemory<ImageBitmap>?> { null }

/** Owned by one workspace. All map access happens on the UI dispatcher.
 * A screen can stop waiting without cancelling a load needed by another screen. */
internal class ArtworkMemory<T : Any>(
    private val scope: CoroutineScope,
    iconBytes: Long = 8L * 1024 * 1024,
    faceBytes: Long = 8L * 1024 * 1024,
    otherBytes: Long = 8L * 1024 * 1024,
    private val bytes: (T) -> Long,
) {
    private val faces = Pool<T>(faceBytes)
    private val icons = Pool<T>(iconBytes)
    private val images = Pool<T>(otherBytes)
    private val pending = mutableMapOf<String, Deferred<T?>>()
    private val slots = Semaphore(4)
    private var generation = 0

    fun peek(url: String): T? = faces[url] ?: icons[url] ?: images[url]

    suspend fun load(url: String, character: Boolean = false, decode: suspend () -> T): T? {
        peek(url)?.let { return it }
        pending[url]?.let { return it.await() }
        val version = generation
        val task = scope.async(start = CoroutineStart.LAZY) {
            try {
                val value = slots.withPermit { decode() }
                if (version == generation) {
                    val size = bytes(value)
                    val pool = when {
                        character -> faces
                        size <= 512L * 1024 -> icons
                        else -> images
                    }
                    pool.put(url, value, size)
                }
                value
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            } finally {
                if (version == generation) pending.remove(url)
            }
        }
        pending[url] = task
        return task.await()
    }

    fun clear() {
        generation++
        val jobs = pending.values.toList()
        pending.clear()
        jobs.forEach { it.cancel() }
        faces.clear()
        icons.clear()
        images.clear()
    }

    private class Pool<T>(private val limit: Long) {
        private val entries = linkedMapOf<String, Pair<T, Long>>()
        private var used = 0L

        operator fun get(url: String): T? {
            val entry = entries.remove(url) ?: return null
            entries[url] = entry
            return entry.first
        }

        fun put(url: String, value: T, size: Long) {
            if (size !in 1..minOf(limit, 4L * 1024 * 1024)) return
            while (used + size > limit || entries.size >= 256) {
                used -= entries.remove(entries.keys.first())!!.second
            }
            entries[url] = value to size
            used += size
        }

        fun clear() {
            entries.clear()
            used = 0L
        }
    }
}
