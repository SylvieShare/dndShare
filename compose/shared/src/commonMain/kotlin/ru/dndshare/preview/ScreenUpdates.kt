package ru.dndshare.preview

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import ru.dndshare.data.ScreenChannel

@Composable
internal fun ScreenUpdates(
    id: String,channel: ScreenChannel?,request: Request<*>,interval: Long,action: Action? = null, onEvent: () -> Unit = {},
) {
    val sessions = LocalSpace.current.sessions
    val offline = LocalOffline.current
    val active = channel != null || LocalForeground.current
    val notify by rememberUpdatedState(onEvent)
    LaunchedEffect(sessions,id,channel,request,offline,active) {
        if (!active || !(channel?.canRefresh(offline) ?: !offline)) return@LaunchedEffect
        // Both notifications and the fallback clock feed a single conflated reader.
        val heartbeats = flow {
            while (currentCoroutineContext().isActive) {
                delay(interval)
                emit(Unit)
            }
        }
        val events = if (channel==null) emptyFlow() else sessions.screenEvents(id,channel).onEach { notify() }
        merge(heartbeats,events).conflate().collect {
            delay(100)
            snapshotFlow { !request.loading && action?.busy != true }.first { it }
            request.retry()
        }
    }
}
