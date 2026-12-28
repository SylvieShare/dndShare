package ru.dndshare.data

import kotlinx.coroutines.sync.*

/** Position only. Server timers, descriptions and paused state must never come from this store. */
class TimerPositions internal constructor(private val local:LocalStore,private val prior:PriorSession?) {
    private val lock=Mutex()
    private fun key(view:SessionView):String {
        require(view.master)
        return "timer-positions:"+segment(view.session.uuid)
    }
    suspend fun read(view:SessionView,ids:Set<String>):Map<String,BoardPoint> {
        val name=key(view)
        val current=try { local.record<Map<String,BoardPoint>>(name) } catch (_:IllegalArgumentException) { null }
        return (current ?: prior?.timers(view).orEmpty()).filterKeys { it in ids }
    }
    suspend fun move(view:SessionView,ids:Set<String>,id:String,point:BoardPoint) = lock.withLock {
        val name=key(view)
        require(id in ids && (id.toLongOrNull() ?: 0)>0 && ids.size<=12)
        val positions=read(view,ids)+(id to point)
        local.cache(name,positions)
    }
}
