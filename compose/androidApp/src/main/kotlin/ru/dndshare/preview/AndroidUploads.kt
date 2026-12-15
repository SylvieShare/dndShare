package ru.dndshare.preview

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.*
import ru.dndshare.data.*

internal class AndroidUploads(private val activity: ComponentActivity) : UploadPicker {
    private var result: CompletableDeferred<Uri?>? = null
    private val choose = activity.registerForActivityResult(ActivityResultContracts.GetContent()) { result?.complete(it) }

    override suspend fun upload(kind:UploadKind):Response {
        if (result != null) return Response(409)
        val deferred = CompletableDeferred<Uri?>()
        result = deferred
        val uri = try {
            choose.launch(kind.family+"/*")
            deferred.await()
        } finally { result = null } ?: return Response(204)
        if (uri.scheme != "content") return Response(400)
        val platform = (activity.application as PreviewApplication).platform
        return withContext(Dispatchers.IO) {
            val resolver = activity.contentResolver
            val mime = resolver.getType(uri) ?: return@withContext Response(400)
            if (!kind.accepts(mime)) return@withContext Response(400)
            val fields = arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE)
            val name = resolver.query(uri,fields,null,null,null)?.use { cursor ->
                if (!cursor.moveToFirst()) null else {
                    if (!cursor.isNull(1)) {
                        val bytes=cursor.getLong(1)
                        if (bytes==0L) return@withContext Response(400)
                        if (bytes>kind.limitBytes) return@withContext Response(413)
                    }
                    cursor.getString(0)?.replace(Regex("[\\p{Cntrl}\\\\/\";]"),"_")?.take(160)
                }
            } ?: kind.family
            resolver.openInputStream(uri)?.use { platform.uploadFile(kind,name,mime,it) } ?: Response(400)
        }
    }
}
