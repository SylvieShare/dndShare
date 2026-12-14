@file:JvmName("AndroidPlayerVideo")

package ru.dndshare.preview

import android.net.Uri
import android.view.View
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

private class PlayerView(context: android.content.Context) : VideoView(context) {
    private var resume = false
    private val controls = MediaController(context)
    init {
        setMediaController(controls)
        controls.setAnchorView(this)
    }
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility!=View.VISIBLE) {
            resume = isPlaying
            if (resume) pause()
        } else if (resume) {
            resume=false
            start()
        }
    }
    fun release() {
        controls.hide()
        stopPlayback()
        setOnErrorListener(null)
        setOnPreparedListener(null)
    }
}

@Composable
internal actual fun PlayerVideo(address: String,modifier: Modifier,failed: () -> Unit) {
    val error by rememberUpdatedState(failed)
    key(address) {
        AndroidView(factory = { context ->
            PlayerView(context).apply {
                setOnErrorListener { _,_,_ -> error();true }
                setOnPreparedListener { start() }
                setVideoURI(Uri.parse(address))
            }
        },modifier=modifier,onRelease={ it.release() },update={})
    }
}
