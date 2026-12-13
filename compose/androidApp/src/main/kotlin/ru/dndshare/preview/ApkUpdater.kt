package ru.dndshare.preview

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

class UpdateProvider : FileProvider()

internal const val APK_MIME = "application/vnd.android.package-archive"
internal class UpdateProblem(message: String) : Exception(message)
internal data class ReadyApk(val file: File, val version: String)

internal data class Release(val apk: URL, val version: String, val code: Int, val digest: String) {
    companion object {
        fun newer(feed: URL, json: String, packageId: String, installed: Int): Release? {
            val info = JSONObject(json)
            require(info.getString("applicationId") == packageId)
            val code = info.getLong("versionCode")
            require(code in 1..Int.MAX_VALUE.toLong())
            if (code <= installed) return null
            val file = info.getString("apk")
            val digest = info.getString("sha256")
            require(feed.protocol == "https" && file.matches(Regex("[a-zA-Z0-9_-][a-zA-Z0-9_.-]*[.]apk")))
            require(digest.matches(Regex("[a-f0-9]{64}")))
            return Release(URL(feed, file), info.getString("versionName"), code.toInt(), digest)
        }
    }
}

internal class ApkUpdater(private val context: Context) {
    fun check(): Release? {
        val feed = URL(BuildConfig.UPDATE_FEED)
        val data = get(feed) { stream ->
            val bytes = ByteArray(16384)
            var size = 0
            while (size < bytes.size) {
                val n = stream.read(bytes, size, bytes.size - size)
                if (n < 0) break
                size += n
            }
            require(size < bytes.size)
            String(bytes, 0, size, Charsets.UTF_8)
        }
        return Release.newer(feed, data, context.packageName, BuildConfig.VERSION_CODE)
    }

    fun readLocal(uri: Uri): ReadyApk {
        require(uri.scheme == "content")
        return requireNotNull(context.contentResolver.openInputStream(uri)).use { verify(it, null) }
    }

    fun download(release: Release) = get(release.apk) { verify(it, release) }

    private fun <T> get(url: URL, read: (InputStream) -> T): T {
        val connection = url.openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 10000
            connection.readTimeout = 30000
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            require(connection.responseCode == 200)
            return connection.inputStream.use(read)
        } finally {
            connection.disconnect()
        }
    }

    // GET_SIGNATURES is available on API 26 and returns the original signer after key rotation.
    @Suppress("DEPRECATION")
    private fun verify(input: InputStream, release: Release?): ReadyApk {
        val folder = File(context.cacheDir, "updates").apply { mkdirs() }
        val file = File.createTempFile("candidate-", ".apk", folder)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            file.outputStream().use { output ->
                val buffer = ByteArray(65536)
                var total = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    require(total <= 256L * 1024 * 1024)
                    output.write(buffer, 0, n)
                    digest.update(buffer, 0, n)
                }
            }
            if (release != null) {
                val hash = digest.digest().joinToString("") { "%02x".format(it) }
                require(hash == release.digest)
            }
            val pm = context.packageManager
            val info = pm.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_SIGNATURES)
                ?: throw UpdateProblem("Не удалось прочитать APK.")
            val current = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
            val signatures = current.signatures
            if (info.packageName != context.packageName || signatures.isNullOrEmpty() ||
                info.signatures?.toSet() != signatures.toSet()) {
                throw UpdateProblem("Нужен APK DnD Share Preview с той же подписью.")
            }
            if (info.versionCode <= current.versionCode) throw UpdateProblem("В этом APK нет более новой версии.")
            if (release != null) require(info.versionCode == release.code && info.versionName == release.version)
            val destination = File(folder, "preview-${info.versionCode}.apk")
            check(file.renameTo(destination))
            folder.listFiles()?.filter { it.name.startsWith("preview-") && it != destination }?.forEach { it.delete() }
            return ReadyApk(destination, info.versionName ?: info.versionCode.toString())
        } finally {
            file.delete()
        }
    }

    fun install(apk: ReadyApk): Boolean {
        require(apk.file.isFile)
        if (!context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName)))
            return false
        }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".updates", apk.file)
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, APK_MIME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        return true
    }
}
