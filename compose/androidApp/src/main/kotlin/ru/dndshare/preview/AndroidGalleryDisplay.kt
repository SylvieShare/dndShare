package ru.dndshare.preview

import android.graphics.Bitmap
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.window.area.*
import androidx.window.core.ExperimentalWindowApi
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import ru.dndshare.data.*

/** Only this data lives across activity recreation. Never retain a presenter or Activity here. */
internal class CoverRuntime(app:PreviewApplication) {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val images=CoverImages(app,app.platform)
    val player=CoverPlayer(scope,images)
    init {
        scope.launch {
            app.client.account.state.map { it.user?.id }.distinctUntilChanged().collect {
                player.reset()
                images.clear(scope)
            }
        }
    }
}

@OptIn(ExperimentalWindowApi::class)
internal class AndroidGalleryDisplay(private val activity:MainActivity,private val player:CoverPlayer<Bitmap>):GalleryDisplay {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val controller=if (Build.VERSION.SDK_INT>=34) runCatching { WindowAreaController.getOrCreate() }.getOrNull() else null
    private val hinge=activity.packageManager.hasSystemFeature("android.hardware.sensor.hinge_angle")
    private val availability=MutableStateFlow(CoverAccess())
    override val access=availability.asStateFlow()
    override val status=player.status
    private var area:WindowAreaInfo?=null
    private var session:WindowAreaSessionPresenter?=null
    private var content:CoverPhotoView?=null
    private var starting=false
    private var resumed=false
    private var requested=player.image.value!=null && status.value.error==null
    private var sequence=0

    init {
        publish()
        scope.launch {
            controller?.windowAreaInfos?.catch { emit(emptyList()) }?.collect { areas ->
                area=areas.firstOrNull { it.type==WindowAreaInfo.Type.TYPE_REAR_FACING }
                if (session==null) area?.metrics?.bounds?.let {
                    if (it.width()>0 && it.height()>0) player.viewport(CoverSize(it.width(),it.height()))
                }
                publish()
                present()
            }
        }
        scope.launch {
            player.image.collect { bitmap ->
                if (bitmap==null) {
                    if (!status.value.loading) requested=false
                    closeSession()
                } else {
                    content?.show(bitmap)
                    requested=status.value.error==null
                    present()
                }
            }
        }
    }

    private fun publish() {
        val capability=area?.getCapability(WindowAreaCapability.Operation.OPERATION_PRESENT_ON_AREA)?.status
        val available=!starting && (session!=null || capability==WindowAreaCapability.Status.WINDOW_AREA_STATUS_AVAILABLE)
        val reason=when {
            available -> ""
            starting -> "Подтвердите показ в системном окне."
            capability==null || capability==WindowAreaCapability.Status.WINDOW_AREA_STATUS_UNSUPPORTED ->
                "На этом устройстве система не поддерживает показ на двух экранах."
            else -> "Разверните устройство и откройте приложение на внутреннем экране."
        }
        availability.value=CoverAccess(hinge || area!=null || session!=null,available,reason)
    }

    override fun show(owner:String,photos:List<CoverPhoto>,uid:String?) {
        if (!access.value.available || !resumed || starting) return
        requested=true
        player.show(owner,photos,uid)
        present()
    }
    override fun update(owner:String,photos:List<CoverPhoto>)=player.update(owner,photos)
    override fun pause(owner:String)=player.pause(owner)
    override fun stop(owner:String) {
        if (status.value.owner!=owner) return
        requested=false
        player.stop(owner)
        closeSession()
    }

    fun resume() { resumed=true;present() }
    fun pauseActivity() { resumed=false }
    fun background() {
        if (player.image.value!=null && status.value.error==null) requested=true
    }

    private fun present() {
        val target=area ?: return
        if (!resumed || !requested || starting || session!=null || !access.value.available ||
            player.image.value==null || status.value.loading || controller==null) return
        starting=true
        publish()
        requested=false
        val token=++sequence
        val callback=object:WindowAreaPresentationSessionCallback {
            private var started=false
            override fun onSessionStarted(session:WindowAreaSessionPresenter) {
                val presenter=session
                val bitmap=player.image.value
                if (sequence!=token || bitmap==null || activity.isFinishing || activity.isDestroyed) {
                    presenter.close()
                    return
                }
                started=true
                starting=false
                this@AndroidGalleryDisplay.session=presenter
                try {
                    val view=CoverPhotoView(presenter.context,player::viewport)
                    content=view
                    view.show(bitmap)
                    presenter.setContentView(view)
                    player.visible(true)
                    publish()
                } catch (_:Exception) {
                    closeSession()
                    player.denied("Не удалось открыть внешний экран.")
                }
            }
            override fun onSessionEnded(t:Throwable?) {
                if (sequence!=token) return
                content?.clear()
                content=null
                session=null
                starting=false
                player.visible(false)
                if (!started) {
                    requested=false
                    player.denied("Показ отменён. Чтобы повторить, выберите фото ещё раз.")
                } else requested=!resumed
                publish()
            }
            override fun onContainerVisibilityChanged(isVisible:Boolean) {
                if (sequence==token && started) player.visible(isVisible)
            }
        }
        try {
            controller.presentContentOnWindowArea(target.token,activity,ContextCompat.getMainExecutor(activity),callback)
        } catch (_:Exception) {
            starting=false
            sequence++
            player.denied("Не удалось запустить показ. Проверьте положение устройства.")
            publish()
        }
    }

    private fun closeSession() {
        sequence++
        starting=false
        content?.clear()
        content=null
        val previous=session
        session=null
        player.visible(false)
        runCatching { previous?.close() }
        publish()
    }
    fun dispose() {
        scope.cancel()
        closeSession()
        if (activity.isFinishing) player.reset()
    }
}
