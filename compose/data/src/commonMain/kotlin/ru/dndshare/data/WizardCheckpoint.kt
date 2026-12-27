package ru.dndshare.data

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One editor owns the exact revision it read. All writes and reopenings in this workspace
 * share a FIFO lock, including the last keystroke when the editor leaves composition. */
class WizardCheckpoint<T> internal constructor(
    private val store:LocalStore, private val gate:Mutex, private val key:String,
    private var expected:String?, val initial:T, private val encode:(T)->String,
) {
    private var closed=false

    suspend fun save(value:T) = withContext(NonCancellable) {
        gate.withLock {
            if (closed) return@withLock
            val next=encode(value)
            if (next!=expected) {
                store.commit(key,expected,next)
                expected=next
            } else if (store.read(key)!=expected) {
                throw Problem(409,"Черновик изменился в другом окне. Откройте его заново.")
            }
        }
    }

    /** Never erase edits another window made during the create request. */
    suspend fun complete() = withContext(NonCancellable) {
        gate.withLock {
            if (!closed) {
                closed=true
                expected?.let { store.replace(key,it,null) }
            }
        }
    }
}
