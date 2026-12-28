package ru.dndshare.preview

import androidx.compose.runtime.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import ru.dndshare.data.LiveSession

/** A requested version is not an acknowledgement. Retry a failed read while the stream is ahead. */
@Composable
internal fun RefreshLiveSheet(
    identity: Any, live: LiveSession, target: Long?, version: Long, ready: Boolean, refresh: () -> Unit,
) {
    val allowed by rememberUpdatedState(ready)
    val retry by rememberUpdatedState(refresh)
    val behind = target != null && target > version
    LaunchedEffect(identity, target, live.connected, live.reload, behind) {
        if (!live.connected || !behind) return@LaunchedEffect
        var pause = 1500L
        while (true) {
            snapshotFlow { allowed }.first { it }
            retry()
            delay(pause)
            pause = minOf(pause * 2, 30000L)
        }
    }
}
