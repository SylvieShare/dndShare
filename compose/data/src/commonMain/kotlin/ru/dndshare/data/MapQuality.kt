package ru.dndshare.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*

/** A rendering preference belongs to this device, never to the shared camera or map. */
class MapQuality internal constructor(private val store:LocalStore,private val inherited:Boolean=false) {
    private val key="device:maps:force-lod"
    private val lock=Mutex()
    private val state=MutableStateFlow<Boolean?>(null)
    val forced=state.asStateFlow()

    suspend fun restore() = lock.withLock {
        if (state.value!=null) return@withLock
        state.value=try {
            val value=store.read(key)
            if (value==null && inherited) {
                store.replace(key,null,"true") || store.read(key)=="true"
            } else value=="true"
        } catch (e:CancellationException) { throw e }
        catch (_:Exception) { inherited }
    }

    suspend fun set(enabled:Boolean) = lock.withLock {
        store.cache(key,enabled)
        state.value=enabled
    }
}
