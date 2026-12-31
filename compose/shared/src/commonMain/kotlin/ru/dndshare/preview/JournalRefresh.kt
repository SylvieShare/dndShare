package ru.dndshare.preview

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import ru.dndshare.data.*

/** One reader per visible resource. A foreground change or an editor cancels an older network read. */
@Composable
internal fun <T> rememberForegroundRequest(vararg keys: Any?, paused: Boolean=false, load: suspend () -> T): Request<T> {
    val request=remember(*keys) { Request<T>() }
    val foreground=LocalForeground.current
    val offline=LocalOffline.current
    val latest by rememberUpdatedState(load)
    // A background/foreground pair can occur between frames with no change in the final flag.
    val start=LocalForegroundStart.current
    LaunchedEffect(request,request.revision,paused,foreground,start,offline) {
        if (paused || !foreground) return@LaunchedEffect
        if (offline) {
            request.failure="Нет связи с сервером."
            request.loading=false
            return@LaunchedEffect
        }
        while (isActive) {
            request.loading=true
            try {
                val fresh=withContext(Dispatchers.Default) { latest() }
                ensureActive()
                request.value=fresh
                request.failure=null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                request.failure=e.explanation()
                if (e is Problem && e.status in setOf(401,403,404)) {
                    request.value=null
                    break
                }
            } finally { request.loading=false }
            if (request.value==null) break
            delay(12000)
        }
    }
    return request
}
