package ru.dndshare.data

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlin.math.*

data class CoverPhoto(val uid:String,val full:List<String>,val preview:List<String>)

data class CoverSize(val width:Int,val height:Int) {
    init { require(width>0 && height>0) }
    val shape get()=width.compareTo(height)
    val ratio get()=width.toDouble()/height
}

data class CoverAccess(val foldable:Boolean=false,val available:Boolean=false,val reason:String="")
data class CoverStatus(
    val owner:String="",val uid:String="",val automatic:Boolean=false,val loading:Boolean=false,
    val visible:Boolean=false,val error:String?=null,
)

/** Only the gallery controls know about this port. A device without a second display has no port. */
interface GalleryDisplay {
    val access:StateFlow<CoverAccess>
    val status:StateFlow<CoverStatus>
    fun show(owner:String,photos:List<CoverPhoto>,uid:String?=null)
    fun update(owner:String,photos:List<CoverPhoto>)
    fun pause(owner:String)
    fun stop(owner:String)
}

interface CoverLoader<T:Any> {
    suspend fun size(photo:CoverPhoto):CoverSize
    suspend fun load(photo:CoverPhoto):T
    suspend fun prefetch(photo:CoverPhoto)
}

internal fun chooseCover(sizes:Map<CoverPhoto,CoverSize>,screen:CoverSize,current:String?,advance:Boolean):CoverPhoto? {
    val matching=sizes.filterValues { it.shape==screen.shape }
    val candidates=matching.ifEmpty { sizes.filterValues { it.shape==0 } }
    val pool=candidates.keys.toList()
    val index=pool.indexOfFirst { it.uid==current }
    if (index>=0) return pool[(index+if(advance) 1 else 0)%pool.size]
    return candidates.ifEmpty { sizes }.minByOrNull { abs(ln(it.value.ratio/screen.ratio)) }?.key
}

/** Main-thread player survives activity recreation. Decoding and disk IO are delegated to the loader. */
class CoverPlayer<T:Any>(private val scope:CoroutineScope,private val loader:CoverLoader<T>) {
    private val current=MutableStateFlow(CoverStatus())
    val status=current.asStateFlow()
    private val frame=MutableStateFlow<T?>(null)
    val image=frame.asStateFlow()
    private var screen=CoverSize(1,2)
    private var queue=emptyList<CoverPhoto>()
    private val sizes=linkedMapOf<CoverPhoto,CoverSize>()
    private var job:Job?=null
    private var timer:Job?=null
    private var generation=0L
    private var selected:CoverPhoto?=null
    private var pending:CoverPhoto?=null
    private val state get()=current.value

    private fun cancel() {
        generation++
        job?.cancel()
        timer?.cancel()
    }

    private fun validPhotos(photos:List<CoverPhoto>) =
        photos.filter { it.uid.isNotBlank() && it.full.isNotEmpty() }.distinctBy { it.uid }

    fun show(owner:String,photos:List<CoverPhoto>,uid:String?=null) {
        require(owner.isNotBlank())
        val valid=validPhotos(photos)
        if (valid.isEmpty() || uid!=null && valid.none { it.uid==uid }) return
        if (owner!=state.owner) reset()
        if (selected!=null && selected !in valid) clearFrame()
        queue=valid
        sizes.keys.retainAll(queue.toSet())
        current.value=state.copy(owner=owner,automatic=uid==null,error=null)
        request(uid)
    }

    fun update(owner:String,photos:List<CoverPhoto>) {
        if (state.owner!=owner || owner.isBlank() || photos==queue) return
        val valid=validPhotos(photos)
        if (valid.isEmpty()) { reset();return }
        if (!state.automatic) {
            if (state.loading && pending !in valid || !state.loading && selected !in valid) reset()
            else {
                queue=valid
                if (selected!=null && selected !in valid) clearFrame()
            }
            return
        }
        queue=valid
        sizes.keys.retainAll(queue.toSet())
        if (selected !in valid) clearFrame()
        request(keep=true)
    }

    private fun clearFrame() {
        selected=null
        current.value=state.copy(uid="",visible=false)
        frame.value=null
    }

    fun viewport(size:CoverSize) {
        val rotated=screen.shape!=size.shape
        screen=size
        if (rotated && state.automatic) request()
    }

    fun visible(value:Boolean) {
        if (state.visible==value) return
        current.value=state.copy(visible=value)
        schedule()
    }

    private fun schedule() {
        timer?.cancel()
        if (state.visible && state.automatic && !state.loading) timer=scope.launch {
            delay(60_000)
            request(advance=true)
        }
    }

    private fun request(uid:String?=null,advance:Boolean=false,keep:Boolean=false) {
        cancel()
        val token=generation
        pending=queue.find { it.uid==uid }
        current.value=state.copy(loading=true,error=null)
        job=scope.launch {
            val candidates=linkedMapOf<CoverPhoto,CoverSize>()
            if (uid==null) for (photo in queue) {
                val size=try { sizes[photo] ?: loader.size(photo) }
                    catch (e:CancellationException) { throw e }
                    catch (_:Exception) { continue }
                ensureActive()
                sizes[photo]=size
                candidates[photo]=size
            }
            while (isActive && generation==token) {
                val photo=if (uid!=null) pending else chooseCover(candidates,screen,if (advance || keep) state.uid else null,advance)
                if (photo==null) break
                val loaded=try { if (selected==photo) frame.value ?: loader.load(photo) else loader.load(photo) }
                    catch (e:CancellationException) { throw e }
                    catch (_:Exception) {
                        if (uid!=null) break
                        candidates.remove(photo)
                        continue
                    }
                ensureActive()
                if (generation!=token) return@launch
                selected=photo
                pending=null
                current.value=state.copy(uid=photo.uid,loading=false,error=null)
                frame.value=loaded
                schedule()
                if (uid==null) {
                    val rotated=CoverSize(screen.height,screen.width)
                    val next=chooseCover(candidates,screen,photo.uid,true)
                    for (candidate in listOfNotNull(next,chooseCover(candidates,rotated,null,false)).distinct()) {
                        ensureActive()
                        if (candidate!=photo) try { loader.prefetch(candidate) }
                        catch (e:CancellationException) { throw e }
                        catch (_:Exception) { /* The next display attempt can retry. */ }
                    }
                }
                return@launch
            }
            if (generation!=token) return@launch
            pending=null
            current.value=state.copy(loading=false,automatic=state.automatic && selected!=null,
                error="Не удалось загрузить фото. Проверьте подключение и доступ.")
            schedule()
        }
    }

    fun pause(owner:String) {
        if (owner!=state.owner) return
        cancel()
        pending=null
        current.value=state.copy(automatic=false,loading=false)
    }
    fun denied(message:String) {
        pause(state.owner)
        current.value=state.copy(visible=false,error=message)
    }
    fun stop(owner:String) { if (owner==state.owner) reset() }
    fun reset() {
        cancel()
        queue=emptyList()
        pending=null
        sizes.clear()
        selected=null
        current.value=CoverStatus()
        frame.value=null
    }
}
