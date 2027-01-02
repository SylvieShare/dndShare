package ru.dndshare.preview

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import ru.dndshare.data.ScreenChannel

// Every return needs a fresh grant even if the hidden state never got a frame.
@Composable
internal fun <T> rememberPublicScreenRequest(
    source: Any, code: String, networkRestored: Int, load: suspend () -> T,
): Request<T> = rememberRequest(source,code,LocalForegroundStart.current,networkRestored,
    retainOnFailure=false,load=load)

@Composable
internal fun ScreenUpdates(
    id: String,channel: ScreenChannel?,request: Request<*>,interval: Long,action: Action? = null,
    publicUpdates: Flow<Unit>? = null,onEvent: () -> Unit = {},
) {
    val sessions = if (publicUpdates==null && channel!=null) LocalSpace.current.sessions else null
    val offline = LocalOffline.current
    val active = channel != null || LocalForeground.current
    val notify by rememberUpdatedState(onEvent)
    LaunchedEffect(sessions,id,channel,request,offline,active,publicUpdates) {
        if (!active || !(channel?.canRefresh(offline) ?: !offline)) return@LaunchedEffect
        // Both notifications and the fallback clock feed a single conflated reader.
        val heartbeats = flow {
            while (currentCoroutineContext().isActive) {
                delay(interval)
                emit(Unit)
            }
        }
        val events = (publicUpdates ?: channel?.let { sessions?.screenEvents(id,it) } ?: emptyFlow())
            .onEach { notify() }
        merge(heartbeats,events).conflate().collect {
            delay(100)
            snapshotFlow { !request.loading && action?.busy != true }.first { it }
            request.retry()
        }
    }
}
