@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package ru.dndshare.preview

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitViewController
import platform.AVFoundation.*
import platform.AVKit.AVPlayerViewController
import platform.Foundation.NSURL
import kotlinx.coroutines.delay

@Composable
internal actual fun PlayerVideo(address: String,modifier: Modifier,failed: () -> Unit) {
    val error by rememberUpdatedState(failed)
    key(address) {
        val url = remember { NSURL.URLWithString(address) }
        if (url==null) { LaunchedEffect(Unit) { error() };return@key }
        val playback = remember { AVPlayer(uRL=url) }
        DisposableEffect(playback) {
            playback.play()
            onDispose { playback.pause();playback.replaceCurrentItemWithPlayerItem(null) }
        }
        LaunchedEffect(playback) {
            while (true) {
                if (playback.error!=null || playback.currentItem?.error!=null) {
                    error()
                    break
                }
                delay(800)
            }
        }
        UIKitViewController(
            factory={ AVPlayerViewController().apply { player=playback;showsPlaybackControls=true } },
            modifier=modifier,
        )
    }
}
