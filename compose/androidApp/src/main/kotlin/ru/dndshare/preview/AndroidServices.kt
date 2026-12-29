package ru.dndshare.preview

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.net.HttpCookie
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import ru.dndshare.data.*

private val origin = if (BuildConfig.BUILD_TYPE == "smoke") "http://127.0.0.1:18645" else "https://dndshare.ru"
private const val alias = "dndshare-preview-session"

private class Cookies(context: Context) {
    private val preferences = context.getSharedPreferences("private-auth", Context.MODE_PRIVATE)
    private val key: SecretKey by lazy {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keys.getKey(alias, null) as? SecretKey) ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    @Synchronized fun header(): String? {
        val encrypted = preferences.getString("session", null) ?: return null
        if (preferences.getLong("expires", 0) <= System.currentTimeMillis()) return null
        return runCatching {
            val bytes = Base64.decode(encrypted, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, 12))
            cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()
        }.getOrNull()
    }

    @Synchronized fun accept(connection: HttpURLConnection) {
        val names = setOf("sylvieshare-session-id", "sylvieshare-session-uuid")
        val cookies = connection.headerFields.entries.filter { it.key.equals("Set-Cookie", true) }
            .flatMap { it.value }.flatMap { HttpCookie.parse(it) }.filter { it.name in names }
        if (cookies.isEmpty()) return
        if (cookies.any { it.value.isEmpty() || it.maxAge == 0L }) {
            check(preferences.edit().clear().commit())
            return
        }
        check(cookies.map { it.name }.toSet() == names)
        val plain = cookies.joinToString("; ") { it.name + "=" + it.value }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val encrypted = Base64.encodeToString(cipher.iv + cipher.doFinal(plain.encodeToByteArray()), Base64.NO_WRAP)
        val lifetime = cookies.minOf { if (it.maxAge > 0) it.maxAge else 2592000L }.coerceAtMost(2592000L)
        check(preferences.edit().putString("session", encrypted)
            .putLong("expires", System.currentTimeMillis() + lifetime * 1000).commit())
    }
}

internal class AndroidServices(context: Context) : Transport, Media, ForegroundEventStream, PhotoUpload {
    private val visible=MutableStateFlow(false)
    override val foreground=visible.asStateFlow()
    private var started=0

    // Activity callbacks run on the main thread. A replacement window can overlap the old one.
    fun windowStarted() { started++;visible.value=true }
    fun windowStopped() {
        started=(started-1).coerceAtLeast(0)
        visible.value=started>0
    }

    private val cookies = Cookies(context.applicationContext)

    private fun connect(address: String) = (URL(address).openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false
        connectTimeout = 10000
        readTimeout = 30000
        useCaches = false
        if (address.startsWith("$origin/api/")) cookies.header()?.let { setRequestProperty("Cookie", it) }
    }

    override suspend fun exchange(path: String, method: String, body: String?) = withContext(Dispatchers.IO) {
        require(path.startsWith("/api/"))
        val connection = connect(origin + path)
        try {
            connection.requestMethod = method
            connection.setRequestProperty("Accept", "application/json")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.encodeToByteArray()) }
            }
            val status = connection.responseCode
            if (status in 200..299) cookies.accept(connection)
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            Response(status, stream?.bufferedReader()?.use { it.readText() }.orEmpty())
        } finally {
            connection.disconnect()
        }
    }

    override suspend fun post(png: ByteArray, target: PhotoDestination): Response = withContext(Dispatchers.IO) {
        val boundary = "dndshare-" + java.util.UUID.randomUUID()
        val prefix = buildString {
            target.decalName?.let { label ->
                append("--$boundary\r\nContent-Disposition: form-data; name=\"category\"\r\n\r\ncustom\r\n")
                append("--$boundary\r\nContent-Disposition: form-data; name=\"name\"\r\n\r\n$label\r\n")
            }
            if (target.creationIcon) append("--$boundary\r\nContent-Disposition: form-data; name=\"purpose\"\r\n\r\ncharacter_icon\r\n")
            val filename=if (target.svg) "icon.svg" else "portrait.png"
            append("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$filename\"\r\n")
            append(if (target.svg) "Content-Type: image/svg+xml\r\n\r\n" else "Content-Type: image/png\r\n\r\n")
        }.encodeToByteArray()
        val suffix = "\r\n--$boundary--\r\n".encodeToByteArray()
        val connection = connect(origin + target.path)
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            if (target.webp) {
                connection.setRequestProperty("Content-Type","image/webp")
                connection.setFixedLengthStreamingMode(png.size)
                connection.outputStream.use { it.write(png) }
            } else {
                connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                connection.setFixedLengthStreamingMode(prefix.size + png.size + suffix.size)
                connection.outputStream.use { it.write(prefix); it.write(png); it.write(suffix) }
            }
            val status = connection.responseCode
            if (status in 200..299) cookies.accept(connection)
            Response(status, if (status in 200..299) connection.inputStream.bufferedReader().use { it.readText() } else "")
        } catch (_: java.io.IOException) { Response(0) } finally { connection.disconnect() }
    }

    override fun open(path: String) = callbackFlow {
        require(path.startsWith("/api/sessions/") || path.startsWith("/api/public/sessions/"))
        val connection = java.util.concurrent.atomic.AtomicReference<HttpURLConnection?>()
        val job = launch(Dispatchers.IO) {
            try {
                val http = connect(origin + path)
                connection.set(http)
                ensureActive()
                http.readTimeout = 65000
                http.setRequestProperty("Accept", "text/event-stream")
                check(http.responseCode == 200)
                http.inputStream.bufferedReader().use { reader ->
                    while (isActive) {
                        val line = reader.readLine() ?: break
                        if (line.startsWith("data:")) send(line.substringAfter(':').trimStart())
                    }
                }
                close()
            } catch (failure: Exception) {
                close(failure)
            } finally { connection.getAndSet(null)?.disconnect() }
        }
        awaitClose {
            job.cancel()
            connection.getAndSet(null)?.let { current ->
                Dispatchers.IO.dispatch(kotlin.coroutines.EmptyCoroutineContext, Runnable { current.disconnect() })
            }
        }
    }

    override suspend fun basis(bytes: ByteArray,level: Int,width: Int,height: Int) = withContext(Dispatchers.Default) {
        NativeBasis.rgba(bytes,level,width,height)
    }

    override suspend fun image(address: String): ByteArray = imageBytes(address,8*1024*1024)

    internal suspend fun imageBytes(address:String,limit:Int):ByteArray = withContext(Dispatchers.IO) {
        val connection = connect(if (address.startsWith("/")) origin + address else address)
        try {
            check(connection.responseCode == 200)
            connection.inputStream.use { stream ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16384)
                while (true) {
                    val n = stream.read(buffer)
                    if (n < 0) break
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    check(out.size() + n <= limit)
                    out.write(buffer, 0, n)
                }
                out.toByteArray()
            }
        } finally {
            connection.disconnect()
        }
    }

    private val focus = MusicFocus(context.applicationContext)
    override fun channel() = AndroidChannel(focus)
    override fun today() = java.time.LocalDate.now().toString()
    override fun localTimestamp(seconds: Double) = java.time.Instant.ofEpochSecond(seconds.toLong())
        .atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy, HH:mm:ss"))

    suspend fun uploadFile(kind:UploadKind,filename: String, mime: String, input: java.io.InputStream): Response {
        require(kind.accepts(mime))
        val boundary = "dndshare-" + java.util.UUID.randomUUID()
        val connection = connect(origin+kind.path).apply { readTimeout=180000 }
        return try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setChunkedStreamingMode(65536)
            connection.setRequestProperty("Content-Type","multipart/form-data; boundary=$boundary")
            connection.outputStream.buffered().use { out ->
                out.write(("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$filename\"\r\n" +
                    "Content-Type: $mime\r\n\r\n").encodeToByteArray())
                val bytes = ByteArray(65536)
                var total = 0
                while (true) {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    val count = input.read(bytes)
                    if (count < 0) break
                    total += count
                    if (total>kind.limitBytes) return Response(413)
                    out.write(bytes,0,count)
                }
                if (total==0) return Response(400)
                out.write("\r\n--$boundary--\r\n".encodeToByteArray())
            }
            val status=connection.responseCode
            if (status in 200..299) cookies.accept(connection)
            val payload=if (status in 200..299 && kind!=UploadKind.Audio)
                connection.inputStream.bufferedReader().use { it.readText() } else ""
            Response(status,payload)
        } catch (_: java.io.IOException) { Response(0) } finally { connection.disconnect() }
    }
}
