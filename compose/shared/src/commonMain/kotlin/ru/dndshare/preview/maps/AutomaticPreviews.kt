package ru.dndshare.preview.maps

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import ru.dndshare.data.*
import ru.dndshare.preview.*

/** A single active ticket follows the visible rows. Stopping scroll or changing a saved
 * version starts a fresh delay. Leaving the screen cancels its request and render. */
@Composable
internal fun LibraryPreviews(grid:LazyGridState,rows:List<MapSummary>,enabled:Boolean,
                             completed:(PreviewTarget,String)->Unit) {
    val index=remember(rows) { rows.mapNotNull { it.previewTarget() }.associateBy { it.id } }
    val visible by remember(grid,index) {
        derivedStateOf { grid.layoutInfo.visibleItemsInfo.mapNotNull { index[it.key as? String] } }
    }
    AutomaticPreviews(if (enabled && !grid.isScrollInProgress) visible else emptyList(),450L,completed)
}

@Composable
internal fun AutomaticPreviews(targets:List<PreviewTarget>,wait:Long,completed:(PreviewTarget,String)->Unit={_,_->}) {
    val space=LocalSpace.current
    val media=LocalMedia.current
    val online=!LocalOffline.current && LocalForeground.current
    val attempted=remember(space,online) { mutableStateMapOf<String,PreviewTarget>() }
    val target=if (online) targets.firstOrNull { attempted[it.id]!=it } else null
    val notify by rememberUpdatedState(completed)
    LaunchedEffect(space,media,target) {
        if (target==null) return@LaunchedEffect
        delay(wait)
        try {
            val url=space.maps.updatePreview(target,space.photos) { data ->
                val (image,approximate)=renderPreview(data,media,space.artwork)
                if (approximate) null else withContext(Dispatchers.Default) { image.frame.previewBytes() }
            }
            ensureActive()
            if (url!=null) notify(target,url)
        } catch (cancel:CancellationException) {
            throw cancel
        } catch (_:Exception) {
            // Background work is optional. Leave the old thumbnail and manual action available.
        }
        ensureActive()
        attempted[target.id]=target
    }
}
