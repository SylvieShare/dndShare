@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)
package ru.dndshare.preview

import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.*
import androidx.compose.ui.unit.dp
import ru.sylvieshare.ui.Share

@JsFun("""(inside, hover, receive) => {
    const hit = e => inside(e.clientX * window.devicePixelRatio, e.clientY * window.devicePixelRatio)
    const hasFiles = e => Array.from(e.dataTransfer?.types || []).includes('Files')
    const over = e => {
        if (!hasFiles(e)) return
        const active = hit(e)
        hover(active)
        if (active) {
            e.preventDefault()
            e.dataTransfer.dropEffect = 'copy'
        }
    }
    const leave = () => hover(false)
    const drop = e => {
        leave()
        if (!hasFiles(e) || !hit(e)) return
        e.preventDefault()
        const files = Array.from(e.dataTransfer.files)
        if (files.length) receive(files)
    }
    const listeners = {dragover:over, dragleave:leave, dragend:leave, drop}
    for (const [type, handler] of Object.entries(listeners)) window.addEventListener(type, handler)
    return () => {
        for (const [type, handler] of Object.entries(listeners)) window.removeEventListener(type, handler)
    }
}""")
private external fun registerPhotoDrop(
    inside: (Float, Float) -> Boolean, hover: (Boolean) -> Unit, receive: (JsAny) -> Unit,
): () -> Unit

@Composable
internal fun browserPhotoDrop(enabled: Boolean, receive: (JsAny) -> Unit): Modifier {
    val active by rememberUpdatedState(enabled)
    val current by rememberUpdatedState(receive)
    var hovered by remember { mutableStateOf(false) }
    var location by remember { mutableStateOf<LayoutCoordinates?>(null) }
    DisposableEffect(Unit) {
        val unregister = registerPhotoDrop({ x, y ->
            val area = location?.takeIf { it.isAttached }?.boundsInWindow()
            area != null && x >= area.left && x < area.right && y >= area.top && y < area.bottom
        }, { hovered = it && active }, { files -> if (active) current(files) })
        onDispose { unregister() }
    }
    return Modifier.onGloballyPositioned { location = it }
        .then(if (enabled && hovered) Modifier.border(2.dp, Share.colors.highlight, MaterialTheme.shapes.medium) else Modifier)
}
