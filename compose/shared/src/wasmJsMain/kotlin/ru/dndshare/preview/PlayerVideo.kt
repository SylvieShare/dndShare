@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)
package ru.dndshare.preview

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.*

@JsFun("""(url,onError) => {
    const video=document.createElement('video')
    video.playsInline=true
    video.controls=true
    video.autoplay=true
    video.preload='metadata'
    video.referrerPolicy='no-referrer'
    // The canvas already paints the letterbox. An opaque fixed overlay
    // can hide controls outside its own rectangle in Chromium with WebGL.
    video.style.cssText='position:fixed;object-fit:contain;display:none;background:transparent;z-index:1'
    video.onerror=onError
    document.body.appendChild(video)
    video.src=url
    return (x,y,w,h,dispose)=>{
        if(dispose){
            video.onerror=null
            video.pause()
            video.removeAttribute('src')
            video.load()
            video.remove()
            return
        }
        const scale=window.devicePixelRatio || 1
        video.style.left=x/scale+'px'
        video.style.top=y/scale+'px'
        video.style.width=w/scale+'px'
        video.style.height=h/scale+'px'
        video.style.display=w>0&&h>0?'block':'none'
    }
}""")
private external fun createPlayer(url: String,failed: () -> Unit): (Float,Float,Float,Float,Boolean) -> Unit

@Composable
internal actual fun PlayerVideo(address: String,modifier: Modifier,failed: () -> Unit) {
    val error by rememberUpdatedState(failed)
    var player by remember(address) { mutableStateOf<((Float,Float,Float,Float,Boolean) -> Unit)?>(null) }
    DisposableEffect(address) {
        val render = createPlayer(address) { error() }
        player=render
        onDispose { render(0f,0f,0f,0f,true) }
    }
    val render = player
    Box(modifier.onGloballyPositioned { item ->
        val rect = item.boundsInWindow()
        render?.invoke(rect.left,rect.top,rect.width,rect.height,false)
    })
}
