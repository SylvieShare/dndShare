package ru.dndshare.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.*
import kotlin.io.encoding.Base64

private const val prefix = "art:v1:"
private const val dictionaryIconLimit = 512 * 1024
private const val dictionaryIndex = prefix + "dictionary"
private val systemImage = Regex("""https://storage\.yandexcloud\.net/dndshare/(system-item-media/[A-Za-z0-9_./-]+|images/[a-fA-F0-9-]{36}\.(png|webp|jpe?g))""")
private val modelPreview = Regex("""/api/maps/models/[a-fA-F0-9]{8}(?:-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}/preview\?sha=[a-fA-F0-9]{64}""")
private val privateAsset = Regex("""/api/maps/models/[a-fA-F0-9-]{36}/(lod|render)\?sha=[a-fA-F0-9]{64}""")

fun isModelPreview(url:String?)=url!=null && modelPreview.matches(url)

/** One atomic row per slot. A collision replaces an image, but can never serve the other URL.
 * Fixed slots bound the cache across crashes and simultaneous tabs, without an eviction log.
 * Account images and revisioned private map geometry use different budgets.
 */
class ArtworkCache internal constructor(private val local: LocalStore?) {
    private enum class Kind(val key: String, val slots: Int, val limit: Int) {
        Photo("p",8,3 * 1024 * 1024), Thumb("t",64,448 * 1024),
        Preview("v",128,128 * 1024), Image("i",192,128 * 1024), Model("m",16,2 * 1024 * 1024)
    }

    private val gate = Mutex()
    private var generation = 0

    // The disk sync and visible sheet have different decoders and size limits.
    // Share only the encoded bytes while readers overlap in this workspace.
    private class ImageRead {
        val lock=Mutex()
        var readers=0
        var bytes:ByteArray?=null
    }
    // A disk write may take hundreds of milliseconds. Acquiring a download
    // or releasing its bytes must never queue behind an unrelated slot write.
    private val readersGate = Mutex()
    private val pending=mutableMapOf<String,ImageRead>()
    // A dictionary sync can arrive after the visible reader returned but
    // before its slot write commits. Keep only the last eight small images.
    private val stagedIcons = linkedMapOf<String,ByteArray>()

    private suspend fun <T> sharedImage(
        address:String, fetch:suspend ()->ByteArray, read:suspend (suspend ()->ByteArray)->T,
    ):T {
        val current=readersGate.withLock { pending.getOrPut(address) { ImageRead() }.also { it.readers++ } }
        try {
            return read {
                current.lock.withLock {
                    readersGate.withLock {
                        if (pending[address]!==current) throw CancellationException("Artwork cache cleared")
                    }
                    current.bytes ?: fetch().also { current.bytes=it }
                }
            }
        } finally {
            withContext(NonCancellable) {
                readersGate.withLock {
                    current.readers--
                    if (current.readers==0 && pending[address]===current) pending.remove(address)
                }
            }
        }
    }

    suspend fun clear() = gate.withLock {
        readersGate.withLock {
            generation++
            pending.clear()
            stagedIcons.clear()
            local?.clear(prefix)
            Unit
        }
    }

    suspend fun <T> handbook(url: String, fetch: suspend () -> ByteArray, decode: (ByteArray) -> T): T =
        handbook(url, fetch, null, decode)

    /** Visible artwork may hand off the optional slot write after decoding.
     * Dictionary synchronisation still waits for durable storage. */
    suspend fun <T> handbook(
        url: String, fetch: suspend () -> ByteArray,
        deferWrite: ((suspend () -> Unit) -> Unit)?, decode: (ByteArray) -> T,
    ): T {
        val address = handbookAddress(url) ?: return decode(fetch())
        return sharedImage(address,fetch) { download ->
            val icon = try {
                local?.read(dictionaryKey(address))?.let { decode(Base64.decode(it)) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            icon ?: load(Kind.Image, address, download, decode, deferWrite)
        }
    }

    /** Retain only icons referenced by the downloaded dictionaries. Ordinary item images use other rows. */
    suspend fun syncDictionaryIcons(
        urls: List<String>,
        fetch: suspend (String) -> ByteArray,
        validate: (ByteArray) -> Boolean,
    ): Boolean {
        val store = local ?: return true
        val addresses = urls.mapNotNull(::handbookAddress).distinct()
        val version = gate.withLock {
            val previous = store.record<Set<String>>(dictionaryIndex).orEmpty()
            val active = addresses.toSet()
            for (removed in previous - active) {
                val key = dictionaryKey(removed)
                store.replace(key, store.read(key), null)
            }
            if (previous != active) store.cache(dictionaryIndex, active)
            generation
        }
        var finished = true
        for (batch in addresses.chunked(3)) {
            val results = coroutineScope {
                batch.map { address -> async {
                    try {
                        sharedImage(address,{fetch(address)}) { download ->
                            val key = dictionaryKey(address)
                            if (store.read(key) == null) {
                                // Check staging first. If the writer has already retired
                                // its bytes, the subsequent store read sees its commit.
                                val staged = readersGate.withLock { stagedIcons[address] }
                                val bytes = staged ?: readSlot(store.read(slotKey(Kind.Image, address)),
                                    address, Kind.Image.limit) ?: download()
                                if (bytes.size in 1..dictionaryIconLimit && validate(bytes)) gate.withLock {
                                    if (version == generation) store.replace(key, null, Base64.encode(bytes))
                                }
                            }
                        }
                        true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                } }.awaitAll()
            }
            if (results.any { !it }) finished = false
        }
        return finished
    }

    private fun handbookAddress(url: String): String? = printImageAddress(url)?.takeIf {
        it.length <= 640 && ".." !in it && (ownedImagePath(it) || systemImage.matches(it))
    }

    private fun dictionaryKey(address: String) = prefix + "d:" + address

    private fun slotKey(kind: Kind, url: String) = prefix + kind.key + ":" + (url.hashCode() and Int.MAX_VALUE) % kind.slots

    private fun readSlot(raw: String?, url: String, limit: Int): ByteArray? {
        val head = "$url\n"
        if (raw == null || !raw.startsWith(head) || raw.length > head.length + 4 * ((limit + 2) / 3)) return null
        return try { Base64.decode(raw, head.length) } catch (_: IllegalArgumentException) { null }
    }

    suspend fun <T> photo(url:String,small:Boolean,fetch:suspend ()->ByteArray,decode:(ByteArray)->T):T {
        val safe=requireNotNull(printImageAddress(url))
        return load(if (small) Kind.Thumb else Kind.Photo,safe,fetch,decode)
    }

    suspend fun <T> preview(url:String,fetch:suspend ()->ByteArray,decode:(ByteArray)->T):T =
        if (isModelPreview(url)) load(Kind.Preview,url,fetch,decode) else decode(fetch())

    suspend fun <T> model(url: String, fetch: suspend () -> ByteArray, decode: (ByteArray) -> T): T =
        if (privateAsset.matches(url)) load(Kind.Model,url,fetch,decode) else decode(fetch())

    private suspend fun <T> load(
        kind: Kind, url: String, fetch: suspend () -> ByteArray, decode: (ByteArray) -> T,
        deferWrite: ((suspend () -> Unit) -> Unit)? = null,
    ): T {
        val store = local ?: return decode(fetch())
        val key = slotKey(kind, url)
        val version = readersGate.withLock { generation }
        val previous = try { store.read(key) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { return decode(fetch()) }
        val saved = readSlot(previous, url, kind.limit)
        if (saved != null) {
            try {
                val value = decode(saved)
                if (value != null) return value
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* Reload a corrupt row from the original URL. */ }
        }
        val bytes = fetch()
        val decoded = decode(bytes)
        if (decoded != null && bytes.size in 1..kind.limit) {
            val save: suspend () -> Unit = {
                try {
                    val next = url + "\n" + Base64.encode(bytes)
                    gate.withLock { if (version == generation) store.replace(key,previous,next) }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { /* Disk quota is independent of the live viewer. */ }
            }
            if (deferWrite == null) save() else {
                readersGate.withLock {
                    if (generation == version) {
                        stagedIcons.remove(url)
                        if (stagedIcons.size >= 8) stagedIcons.remove(stagedIcons.keys.first())
                        stagedIcons[url] = bytes
                    }
                }
                deferWrite {
                    try { save() }
                    finally {
                        withContext(NonCancellable) {
                            readersGate.withLock {
                                if (generation == version && stagedIcons[url] === bytes) stagedIcons.remove(url)
                            }
                        }
                    }
                }
            }
        }
        return decoded
    }
}
