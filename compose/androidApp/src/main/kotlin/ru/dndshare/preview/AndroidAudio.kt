package ru.dndshare.preview

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.*
import ru.dndshare.data.*

internal class AndroidChannel : AudioChannel {
    private var player: MediaPlayer? = null
    private var level = 0f
    override var phase = AudioPhase.Idle
        private set
    private val ready get() = phase in setOf(AudioPhase.Playing, AudioPhase.Paused, AudioPhase.Ended)
    override val position get() = if (ready) (player?.currentPosition ?: 0) / 1000.0 else 0.0
    override val duration get() = if (ready) (player?.duration ?: 0).coerceAtLeast(0) / 1000.0 else 0.0

    override fun open(url: String, start: Double, volume: Float) {
        close()
        phase = AudioPhase.Loading
        level = volume
        val audio = MediaPlayer()
        player = audio
        try {
            audio.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            audio.setOnPreparedListener {
                if (it === player && phase == AudioPhase.Loading) {
                    it.setVolume(level,level)
                    if (start > 0) it.seekTo((start * 1000).toLong(), MediaPlayer.SEEK_CLOSEST)
                    it.start()
                    phase = AudioPhase.Playing
                }
            }
            audio.setOnCompletionListener { if (it === player) phase = AudioPhase.Ended }
            audio.setOnErrorListener { source,_,_ ->
                if (source === player) { close(); phase = AudioPhase.Failed }
                true
            }
            audio.setDataSource(url)
            audio.prepareAsync()
        } catch (_: Exception) { close(); phase = AudioPhase.Failed }
    }

    override fun volume(level: Float) {
        this.level = level
        if (ready) player?.setVolume(level,level)
    }
    override fun pause() {
        if (phase == AudioPhase.Playing) { player?.pause(); phase = AudioPhase.Paused }
    }
    override fun resume() {
        if (phase == AudioPhase.Paused) { player?.start(); phase = AudioPhase.Playing }
    }
    override fun seek(seconds: Double) {
        if (ready) player?.seekTo((seconds * 1000).toLong(), MediaPlayer.SEEK_CLOSEST)
    }
    override fun close() {
        player?.release()
        player = null
        phase = AudioPhase.Idle
    }
}

internal class AndroidTracks(private val activity: ComponentActivity) : TrackPicker {
    private var result: CompletableDeferred<Uri?>? = null
    private val choose = activity.registerForActivityResult(ActivityResultContracts.GetContent()) { result?.complete(it) }

    override suspend fun upload(): Int {
        if (result != null) return 409
        val deferred = CompletableDeferred<Uri?>()
        result = deferred
        val uri = try {
            choose.launch("audio/*")
            deferred.await()
        } finally { result = null } ?: return 204
        if (uri.scheme != "content") return 400
        val platform = (activity.application as PreviewApplication).platform
        return withContext(Dispatchers.IO) {
            val resolver = activity.contentResolver
            val mime = resolver.getType(uri) ?: return@withContext 400
            if (!mime.matches(Regex("audio/[a-zA-Z0-9.+_-]+"))) return@withContext 400
            val fields = arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE)
            val name = resolver.query(uri,fields,null,null,null)?.use { cursor ->
                if (!cursor.moveToFirst()) null else {
                    if (cursor.getLong(1) > 50L*1024*1024) return@withContext 413
                    cursor.getString(0)?.replace(Regex("[\\p{Cntrl}\\\\/\";]"),"_")?.take(160)
                }
            } ?: "audio"
            resolver.openInputStream(uri)?.use { platform.uploadTrack(name,mime,it) } ?: 400
        }
    }
}
