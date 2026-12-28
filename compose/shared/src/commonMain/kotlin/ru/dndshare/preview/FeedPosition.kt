package ru.dndshare.preview

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*

internal data class FeedPosition(val index:Int,val offset:Int,val expired:Boolean=false)

/** Newest-first IDs. LazyColumn only searches for keys in a small range around the viewport. */
internal fun feedPosition(
    previous:List<Long>,next:List<Long>,index:Int,offset:Int,headers:Int=0,
):FeedPosition? {
    if (previous==next || previous.isEmpty() || index<headers) return null
    if (index==0 && offset==0) return if (previous.first()!=next.firstOrNull()) FeedPosition(0,0) else null
    val current=index-headers
    val id=previous.getOrNull(current) ?: return null
    if (next.getOrNull(current)==id) return null
    val retained=next.indexOf(id)
    if (retained>=0) return FeedPosition(retained+headers,offset)
    // An expired row must not leave the reader at an arbitrary numeric index.
    val positions=next.withIndex().associate { it.value to it.index }
    for (distance in 1..previous.size) {
        for (i in listOf(current+distance,current-distance)) {
            val alternative=previous.getOrNull(i) ?: continue
            val position=positions[alternative] ?: continue
            return FeedPosition(position+headers,0,true)
        }
    }
    return FeedPosition(0,0,true)
}

private class FeedIds(var previous:List<Long>)

@Composable
internal fun KeepFeedPosition(
    state:LazyListState,ids:List<Long>,resetKey:Any?,headers:Int=0,expired:()->Unit={},
) {
    val history=remember(state,resetKey,headers) { FeedIds(ids) }
    SideEffect {
        if (history.previous!==ids) {
            val target=feedPosition(history.previous,ids,state.firstVisibleItemIndex,state.firstVisibleItemScrollOffset,headers)
            history.previous=ids
            if (target!=null) {
                state.requestScrollToItem(target.index,target.offset)
                if (target.expired) expired()
            }
        }
    }
}
