package ru.dndshare.preview.characters

import androidx.compose.runtime.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import ru.dndshare.data.*
import ru.dndshare.preview.*

/** Owner data has its own durable sync, and master access follows the session. */
@Composable
internal fun <T> WatchSharedSheet(id:String,version:Long?,request:Request<T>) {
    if (version==null || request.loading) return
    val repo=LocalSpace.current.characters
    val active=LocalForeground.current
    val start=LocalForegroundStart.current
    var lastStart by remember(request,version) { mutableIntStateOf(start) }
    LaunchedEffect(repo,id,version,request,active,start) {
        if (!active) return@LaunchedEffect
        val resumed=lastStart!=start
        lastStart=start
        val revision=request.revision
        val denied=try {
            repo.awaitSharedChange(id,version,resumed)
            null
        } catch (failure:Problem) { failure }
        currentCoroutineContext().ensureActive()
        if (request.loading || request.revision!=revision) return@LaunchedEffect
        if (denied==null) request.retry()
        else {
            request.failureStatus=denied.status
            request.failure=denied.explanation()
            request.value=null
        }
    }
}
