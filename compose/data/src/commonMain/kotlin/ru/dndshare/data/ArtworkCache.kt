package ru.dndshare.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.*
import kotlin.io.encoding.Base64

private const val prefix = "art:v1:"
private val systemImage = Regex("""https://storage\.yandexcloud\.net/dndshare/(system-item-media/[A-Za-z0-9_./-]+|images/[a-fA-F0-9-]{36}\.(png|webp|jpe?g))""")
private val privateAsset = Regex("""/api/maps/models/[a-fA-F0-9-]{36}/(lod|render)\?sha=[a-fA-F0-9]{64}""")

/** One atomic row per slot. A collision replaces an image, but can never serve the other URL.
 * Fixed slots bound the cache across crashes and simultaneous tabs, without an eviction log.
 * Account images and revisioned private map geometry use different budgets.
 */
class ArtworkCache internal constructor(private val local: LocalStore?) {
    private enum class Kind(val key: String, val slots: Int, val limit: Int) {
        Photo("p",8,3 * 1024 * 1024), Thumb("t",64,448 * 1024),
        Image("i",192,128 * 1024), Model("m",16,2 * 1024 * 1024)
    }

    private val gate = Mutex()
    private var generation = 0

    suspend fun clear() = gate.withLock {
        generation++
        local?.clear(prefix)
        Unit
    }

    suspend fun <T> handbook(url: String, fetch: suspend () -> ByteArray, decode: (ByteArray) -> T): T {
        val safe = url.length <= 640 && ".." !in url && (ownedImagePath(url) || systemImage.matches(url))
        return if (safe) load(Kind.Image,url,fetch,decode) else decode(fetch())
    }

    suspend fun <T> photo(url:String,small:Boolean,fetch:suspend ()->ByteArray,decode:(ByteArray)->T):T {
        val safe=requireNotNull(printImageAddress(url))
        return load(if (small) Kind.Thumb else Kind.Photo,safe,fetch,decode)
    }

    suspend fun <T> model(url: String, fetch: suspend () -> ByteArray, decode: (ByteArray) -> T): T =
        if (privateAsset.matches(url)) load(Kind.Model,url,fetch,decode) else decode(fetch())

    private suspend fun <T> load(
        kind: Kind, url: String, fetch: suspend () -> ByteArray, decode: (ByteArray) -> T,
    ): T {
        val store = local ?: return decode(fetch())
        val key = prefix + kind.key + ":" + (url.hashCode() and Int.MAX_VALUE) % kind.slots
        val version = gate.withLock { generation }
        val head = url + "\n"
        val previous = try { store.read(key) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { return decode(fetch()) }
        if (previous != null && previous.startsWith(head) && previous.length <= head.length + 4 * ((kind.limit + 2) / 3)) {
            try {
                val value = decode(Base64.decode(previous,head.length))
                if (value != null) return value
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* Reload a corrupt row from the original URL. */ }
        }
        val bytes = fetch()
        val decoded = decode(bytes)
        if (decoded != null && bytes.size in 1..kind.limit) {
            try {
                val next = head + Base64.encode(bytes)
                gate.withLock { if (version == generation) store.replace(key,previous,next) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* Disk quota is independent of the live viewer. */ }
        }
        return decoded
    }
}
